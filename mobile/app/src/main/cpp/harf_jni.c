#define _GNU_SOURCE
#include <android/log.h>
#include <errno.h>
#include <jni.h>
#include <limits.h>
#include <pthread.h>
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#include "tinyasr.h"
#include "tinylid.h"

#define LOG_TAG "HarfNative"
#define MAX_THREADS 4
#define MAX_ASR_MODEL_BYTES (128u * 1024u * 1024u)
#define MAX_VAD_MODEL_BYTES (16u * 1024u * 1024u)
#define MAX_LID_MODEL_BYTES (32u * 1024u * 1024u)
#define MAX_PUSH_SAMPLES (16000 * 10)
#define MAX_FILE_SAMPLES (16000 * 600)
#define MAX_LID_SAMPLES (16000 * 30)
#define MAX_LANG_ARG_BYTES 128
#define MAX_CONTEXT_ARG_BYTES 4096
#define MAX_TRANSCRIPT_BYTES (16u * 1024u * 1024u)

static cpu_set_t g_pin_set;
static int g_pin_cores = 0;
static int g_all_cores = 0;
static int g_threads = 1;

static void read_cores(void) {
    int cap[CPU_SETSIZE];
    int n = 0;
    int max_cap = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max_cap) max_cap = cap[n];
    }
    g_all_cores = n;
    if (max_cap <= 0) {
        long online = sysconf(_SC_NPROCESSORS_ONLN);
        if (online > 1) {
            g_threads = online < MAX_THREADS ? (int) online : MAX_THREADS;
        }
        return;
    }
    int big = 0;
    for (int i = 0; i < n; i++) {
        if (cap[i] * 10 >= max_cap * 9) big++;
    }
    const int pct = big >= 2 ? 9 : 6;
    CPU_ZERO(&g_pin_set);
    for (int i = 0; i < n; i++) {
        if (cap[i] * 10 >= max_cap * pct) {
            CPU_SET(i, &g_pin_set);
            g_pin_cores++;
        }
    }
    g_threads = g_pin_cores < MAX_THREADS ? g_pin_cores : MAX_THREADS;
    if (g_threads < 1) g_threads = 1;
}

static void init_cores(void) {
    static pthread_once_t once = PTHREAD_ONCE_INIT;
    pthread_once(&once, read_cores);
}

static double monotonic_seconds(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (double) t.tv_sec + (double) t.tv_nsec / 1e9;
}

static void sanitize_ascii(char *buf, size_t max_len) {
    for (size_t i = 0; i < max_len && buf[i] != '\0'; i++) {
        unsigned char c = (unsigned char) buf[i];
        if (c < 0x20 || c > 0x7e) {
            buf[i] = '?';
        }
    }
}

static void throw_exception(JNIEnv *env, const char *class_name, const char *message) {
    if ((*env)->ExceptionCheck(env)) {
        return;
    }
    jclass ex_class = (*env)->FindClass(env, class_name);
    if (ex_class != NULL) {
        char safe[256];
        snprintf(safe, sizeof(safe), "%s", message != NULL ? message : "Native error");
        sanitize_ascii(safe, sizeof(safe));
        (*env)->ThrowNew(env, ex_class, safe);
        (*env)->DeleteLocalRef(env, ex_class);
    }
}

/* Borrows fd owned by ParcelFileDescriptor in Kotlin: reads via pread, never closes fd. */
static uint8_t *read_fd_all(int fd, size_t max_bytes, size_t *out_len) {
    if (fd < 0) return NULL;
    struct stat st;
    if (fstat(fd, &st) != 0 || !S_ISREG(st.st_mode)) return NULL;
    if (st.st_size <= 0 || (uint64_t) st.st_size > (uint64_t) max_bytes) return NULL;

    const size_t total = (size_t) st.st_size;
    uint8_t *buf = (uint8_t *) malloc(total);
    if (buf == NULL) return NULL;

    size_t pos = 0;
    while (pos < total) {
        ssize_t r = pread(fd, buf + pos, total - pos, (off_t) pos);
        if (r < 0) {
            if (errno == EINTR) continue;
            free(buf);
            return NULL;
        }
        if (r == 0) {
            free(buf);
            return NULL;
        }
        pos += (size_t) r;
    }
    *out_len = total;
    return buf;
}

/* Copies an optional UTF-8 byte array into a NUL-terminated buffer without pinning.
 * Returns 1 if non-empty, 0 if NULL/empty, -1 on validation or JNI error (throws). */
static int copy_utf8_arg(JNIEnv *env, jbyteArray arr, char *out, size_t cap) {
    if (arr == NULL) return 0;
    jsize len = (*env)->GetArrayLength(env, arr);
    if ((*env)->ExceptionCheck(env)) return -1;
    if (len == 0) return 0;
    if (len < 0 || (size_t) len >= cap) {
        throw_exception(env, "java/lang/IllegalArgumentException", "UTF-8 argument exceeds limit");
        return -1;
    }
    (*env)->GetByteArrayRegion(env, arr, 0, len, (jbyte *) out);
    if ((*env)->ExceptionCheck(env)) return -1;
    for (jsize i = 0; i < len; i++) {
        if (out[i] == '\0') {
            throw_exception(env, "java/lang/IllegalArgumentException", "Unexpected NUL in argument");
            return -1;
        }
    }
    out[len] = '\0';
    return 1;
}

/* Copies a UTF-8 C string into a jbyteArray so Kotlin decodes real UTF-8 (avoids Modified UTF-8 aborts). */
static jbyteArray cstr_to_byte_array(JNIEnv *env, const char *str) {
    if (str == NULL) return NULL;
    size_t len = strlen(str);
    if (len > (size_t) INT_MAX) {
        throw_exception(env, "java/lang/IllegalStateException", "Native output exceeds array limit");
        return NULL;
    }
    jbyteArray out = (*env)->NewByteArray(env, (jsize) len);
    if (out == NULL || (*env)->ExceptionCheck(env)) return NULL;
    if (len > 0) {
        (*env)->SetByteArrayRegion(env, out, 0, (jsize) len, (const jbyte *) str);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->DeleteLocalRef(env, out);
            return NULL;
        }
    }
    return out;
}

/* Copies count PCM16 shorts from a jshortArray via GetShortArrayRegion (no heap pinning) and scales to [-1, 1]. */
static float *copy_pcm_to_float(JNIEnv *env, jshortArray pcm, jint count, jint max_samples) {
    if (pcm == NULL) {
        throw_exception(env, "java/lang/IllegalArgumentException", "PCM array must not be null");
        return NULL;
    }
    jsize arr_len = (*env)->GetArrayLength(env, pcm);
    if ((*env)->ExceptionCheck(env)) return NULL;
    if (count <= 0 || count > max_samples || count > arr_len) {
        throw_exception(env, "java/lang/IllegalArgumentException", "PCM sample count out of bounds");
        return NULL;
    }
    const size_t n = (size_t) count;
    int16_t *shorts = (int16_t *) malloc(n * sizeof(int16_t));
    float *floats = (float *) malloc(n * sizeof(float));
    if (shorts == NULL || floats == NULL) {
        free(shorts);
        free(floats);
        throw_exception(env, "java/lang/OutOfMemoryError", "Unable to allocate PCM buffer");
        return NULL;
    }
    (*env)->GetShortArrayRegion(env, pcm, 0, count, (jshort *) shorts);
    if ((*env)->ExceptionCheck(env)) {
        free(shorts);
        free(floats);
        return NULL;
    }
    for (size_t i = 0; i < n; i++) {
        floats[i] = (float) shorts[i] / 32768.0f;
    }
    free(shorts);
    return floats;
}

JNIEXPORT void JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativePinFast(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    init_cores();
    if (g_pin_cores > 0 && g_pin_cores < g_all_cores) {
        sched_setaffinity(0, sizeof(g_pin_set), &g_pin_set);
    }
}

JNIEXPORT jint JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeVersion(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return (jint) tinyasr_version();
}

JNIEXPORT jlong JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeLoadAsr(
    JNIEnv *env, jclass clazz, jint asr_fd, jint vad_fd
) {
    (void) clazz;
    size_t asr_len = 0;
    size_t vad_len = 0;
    uint8_t *asr = read_fd_all((int) asr_fd, MAX_ASR_MODEL_BYTES, &asr_len);
    if (asr == NULL) {
        throw_exception(env, "java/io/IOException", "Failed to read Speech model descriptor");
        return 0;
    }
    uint8_t *vad = read_fd_all((int) vad_fd, MAX_VAD_MODEL_BYTES, &vad_len);
    if (vad == NULL) {
        free(asr);
        throw_exception(env, "java/io/IOException", "Failed to read VAD model descriptor");
        return 0;
    }

    char err[256] = {0};
    tinyasr_models *m = tinyasr_load(asr, asr_len, vad, vad_len, err, sizeof(err));
    free(asr);
    free(vad);
    if (m == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "tinyasr_load failed: %s", err);
        throw_exception(env, "java/io/IOException", err[0] != '\0' ? err : "tinyasr_load failed");
        return 0;
    }

    init_cores();
    tinyasr_set_threads(m, (uint32_t) g_threads);
    __android_log_print(
        ANDROID_LOG_DEBUG, LOG_TAG,
        "tinyasr loaded: %d thread(s), pinned %d/%d cores",
        g_threads, g_pin_cores, g_all_cores
    );
    return (jlong) (intptr_t) m;
}

JNIEXPORT void JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeFreeAsr(
    JNIEnv *env, jclass clazz, jlong handle
) {
    (void) env;
    (void) clazz;
    if (handle != 0) {
        tinyasr_free((tinyasr_models *) (intptr_t) handle);
    }
}

JNIEXPORT jbyteArray JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeAsrLangs(
    JNIEnv *env, jclass clazz, jlong handle
) {
    (void) clazz;
    if (handle == 0) return NULL;
    const tinyasr_models *m = (const tinyasr_models *) (intptr_t) handle;
    const uint32_t n = tinyasr_lang_count(m);
    char buf[512];
    size_t pos = 0;
    buf[0] = '\0';
    for (uint32_t i = 0; i < n; i++) {
        const char *code = tinyasr_lang(m, i);
        if (code == NULL) continue;
        size_t len = strlen(code);
        size_t need = len + (pos > 0 ? 1u : 0u);
        if (pos + need >= sizeof(buf)) break;
        if (pos > 0) buf[pos++] = ',';
        memcpy(buf + pos, code, len);
        pos += len;
        buf[pos] = '\0';
    }
    return cstr_to_byte_array(env, buf);
}

JNIEXPORT jlong JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeSessionNew(
    JNIEnv *env, jclass clazz, jlong models_handle,
    jbyteArray langs_utf8, jbyteArray start_lang_utf8, jint beam, jboolean low_cpu
) {
    (void) clazz;
    if (models_handle == 0) {
        throw_exception(env, "java/lang/IllegalStateException", "Speech model handle is closed");
        return 0;
    }
    if (beam < 0 || beam > 8) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Beam width out of bounds");
        return 0;
    }
    char langs_buf[MAX_LANG_ARG_BYTES];
    char start_buf[MAX_LANG_ARG_BYTES];
    int has_langs = copy_utf8_arg(env, langs_utf8, langs_buf, sizeof(langs_buf));
    if (has_langs < 0) return 0;
    int has_start = copy_utf8_arg(env, start_lang_utf8, start_buf, sizeof(start_buf));
    if (has_start < 0) return 0;

    tinyasr_session *s = tinyasr_session_new(
        (const tinyasr_models *) (intptr_t) models_handle,
        has_langs > 0 ? langs_buf : NULL,
        has_start > 0 ? start_buf : NULL,
        monotonic_seconds,
        (uint32_t) beam,
        low_cpu ? 1 : 0
    );
    if (s == NULL) {
        throw_exception(env, "java/lang/IllegalStateException", "tinyasr_session_new failed");
        return 0;
    }
    return (jlong) (intptr_t) s;
}

JNIEXPORT void JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeSessionSetContext(
    JNIEnv *env, jclass clazz, jlong session_handle, jbyteArray words_utf8, jfloat score
) {
    (void) clazz;
    if (session_handle == 0) {
        throw_exception(env, "java/lang/IllegalStateException", "Session handle is closed");
        return;
    }
    char *words_buf = (char *) malloc(MAX_CONTEXT_ARG_BYTES);
    if (words_buf == NULL) {
        throw_exception(env, "java/lang/OutOfMemoryError", "Unable to allocate context buffer");
        return;
    }
    int has_words = copy_utf8_arg(env, words_utf8, words_buf, MAX_CONTEXT_ARG_BYTES);
    if (has_words >= 0) {
        tinyasr_session_set_context(
            (tinyasr_session *) (intptr_t) session_handle,
            has_words > 0 ? words_buf : NULL,
            NULL,
            NULL,
            score
        );
    }
    free(words_buf);
}

JNIEXPORT jbyteArray JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeSessionPush(
    JNIEnv *env, jclass clazz, jlong session_handle, jshortArray pcm, jint count
) {
    (void) clazz;
    if (session_handle == 0) {
        throw_exception(env, "java/lang/IllegalStateException", "Session handle is closed");
        return NULL;
    }
    float *floats = copy_pcm_to_float(env, pcm, count, MAX_PUSH_SAMPLES);
    if (floats == NULL) return NULL;

    const char *events = tinyasr_session_push(
        (tinyasr_session *) (intptr_t) session_handle, floats, (size_t) count
    );
    free(floats);
    return cstr_to_byte_array(env, events);
}

JNIEXPORT jbyteArray JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeSessionFinish(
    JNIEnv *env, jclass clazz, jlong session_handle
) {
    (void) clazz;
    if (session_handle == 0) {
        throw_exception(env, "java/lang/IllegalStateException", "Session handle is closed");
        return NULL;
    }
    const char *events = tinyasr_session_finish((tinyasr_session *) (intptr_t) session_handle);
    return cstr_to_byte_array(env, events);
}

JNIEXPORT void JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeSessionFree(
    JNIEnv *env, jclass clazz, jlong session_handle
) {
    (void) env;
    (void) clazz;
    if (session_handle != 0) {
        tinyasr_session_free((tinyasr_session *) (intptr_t) session_handle);
    }
}

static int append_file_pieces(JNIEnv *env, tinyasr_file *f, char **json_ptr, size_t *len_ptr, size_t *cap_ptr, int *pieces_ptr) {
    const char *piece;
    while ((piece = tinyasr_file_next(f)) != NULL) {
        size_t plen = strlen(piece);
        if (plen > MAX_TRANSCRIPT_BYTES || *len_ptr + 3u > MAX_TRANSCRIPT_BYTES ||
            plen > MAX_TRANSCRIPT_BYTES - *len_ptr - 3u) {
            throw_exception(env, "java/lang/IllegalStateException", "Transcript output exceeds size cap");
            return 0;
        }
        size_t need = *len_ptr + plen + 3u;
        if (need > *cap_ptr) {
            while (*cap_ptr < need) {
                *cap_ptr = (*cap_ptr > MAX_TRANSCRIPT_BYTES / 2u) ? MAX_TRANSCRIPT_BYTES : (*cap_ptr) * 2u;
            }
            char *grown = (char *) realloc(*json_ptr, *cap_ptr);
            if (grown == NULL) {
                throw_exception(env, "java/lang/OutOfMemoryError", "Unable to grow output buffer");
                return 0;
            }
            *json_ptr = grown;
        }
        if ((*pieces_ptr)++ > 0) (*json_ptr)[(*len_ptr)++] = ',';
        memcpy(*json_ptr + *len_ptr, piece, plen);
        *len_ptr += plen;
    }
    return 1;
}

JNIEXPORT jbyteArray JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeTranscribeFile(
    JNIEnv *env, jclass clazz, jlong models_handle,
    jshortArray pcm, jint count, jbyteArray langs_utf8, jbyteArray words_utf8, jint beam
) {
    (void) clazz;
    if (models_handle == 0) {
        throw_exception(env, "java/lang/IllegalStateException", "Speech model handle is closed");
        return NULL;
    }
    if (beam < 0 || beam > 8) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Beam width out of bounds");
        return NULL;
    }
    char langs_buf[MAX_LANG_ARG_BYTES];
    int has_langs = copy_utf8_arg(env, langs_utf8, langs_buf, sizeof(langs_buf));
    if (has_langs < 0) return NULL;

    char *words_buf = NULL;
    int has_words = 0;
    if (words_utf8 != NULL) {
        words_buf = (char *) malloc(MAX_CONTEXT_ARG_BYTES);
        if (words_buf == NULL) {
            throw_exception(env, "java/lang/OutOfMemoryError", "Unable to allocate context buffer");
            return NULL;
        }
        has_words = copy_utf8_arg(env, words_utf8, words_buf, MAX_CONTEXT_ARG_BYTES);
        if (has_words < 0) {
            free(words_buf);
            return NULL;
        }
    }

    float *floats = copy_pcm_to_float(env, pcm, count, MAX_FILE_SAMPLES);
    if (floats == NULL) {
        free(words_buf);
        return NULL;
    }

    tinyasr_file *f = tinyasr_file_new(
        (const tinyasr_models *) (intptr_t) models_handle,
        has_langs > 0 ? langs_buf : NULL,
        (uint32_t) beam
    );
    if (f == NULL) {
        free(words_buf);
        free(floats);
        throw_exception(env, "java/lang/IllegalStateException", "tinyasr_file_new failed");
        return NULL;
    }
    if (has_words > 0) {
        tinyasr_file_set_context(f, words_buf, NULL, NULL, 1.5f);
    }
    free(words_buf);

    size_t cap = 4096;
    size_t len = 0;
    char *json = (char *) malloc(cap);
    if (json == NULL) {
        free(floats);
        tinyasr_file_free(f);
        throw_exception(env, "java/lang/OutOfMemoryError", "Unable to allocate output buffer");
        return NULL;
    }
    json[len++] = '[';
    int pieces = 0;

    /* Feed in bounded chunks so tinyasr's sliding window keeps peak RAM small. */
    const size_t total = (size_t) count;
    const size_t step = 16000u * 4u;
    size_t pos = 0;
    while (pos < total) {
        size_t n = (total - pos < step) ? (total - pos) : step;
        tinyasr_file_push(f, floats + pos, n);
        pos += n;
        if (!append_file_pieces(env, f, &json, &len, &cap, &pieces)) {
            free(floats);
            free(json);
            tinyasr_file_free(f);
            return NULL;
        }
    }
    free(floats);
    tinyasr_file_finish(f);
    if (!append_file_pieces(env, f, &json, &len, &cap, &pieces)) {
        free(json);
        tinyasr_file_free(f);
        return NULL;
    }
    json[len++] = ']';
    json[len] = '\0';
    tinyasr_file_free(f);

    jbyteArray out = cstr_to_byte_array(env, json);
    free(json);
    return out;
}

JNIEXPORT jlong JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeLoadLid(
    JNIEnv *env, jclass clazz, jint lid_fd
) {
    (void) clazz;
    size_t lid_len = 0;
    uint8_t *buf = read_fd_all((int) lid_fd, MAX_LID_MODEL_BYTES, &lid_len);
    if (buf == NULL) {
        throw_exception(env, "java/io/IOException", "Failed to read language ID descriptor");
        return 0;
    }
    TinylidModel *m = tinylid_load(buf, lid_len);
    free(buf);
    if (m == NULL) {
        throw_exception(env, "java/io/IOException", "tinylid_load failed");
        return 0;
    }
    return (jlong) (intptr_t) m;
}

JNIEXPORT void JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeFreeLid(
    JNIEnv *env, jclass clazz, jlong handle
) {
    (void) env;
    (void) clazz;
    if (handle != 0) {
        tinylid_free((TinylidModel *) (intptr_t) handle);
    }
}

JNIEXPORT jbyteArray JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeLidLangs(
    JNIEnv *env, jclass clazz, jlong handle
) {
    (void) clazz;
    if (handle == 0) return NULL;
    const TinylidModel *m = (const TinylidModel *) (intptr_t) handle;
    const uint32_t n = tinylid_num_languages(m);
    char buf[1024];
    size_t pos = 0;
    buf[0] = '\0';
    for (uint32_t i = 0; i < n; i++) {
        const char *code = tinylid_language(m, i);
        if (code == NULL) continue;
        size_t len = strlen(code);
        size_t need = len + (pos > 0 ? 1u : 0u);
        if (pos + need >= sizeof(buf)) break;
        if (pos > 0) buf[pos++] = ',';
        memcpy(buf + pos, code, len);
        pos += len;
        buf[pos] = '\0';
    }
    return cstr_to_byte_array(env, buf);
}

JNIEXPORT jfloatArray JNICALL
Java_com_afshinjalili_harf_engine_local_TinyAsrBridge_nativeLidPredict(
    JNIEnv *env, jclass clazz, jlong handle,
    jshortArray pcm, jint count, jbyteArray allowed_utf8, jboolean exact
) {
    (void) clazz;
    if (handle == 0) {
        throw_exception(env, "java/lang/IllegalStateException", "Language ID handle is closed");
        return NULL;
    }
    const TinylidModel *m = (const TinylidModel *) (intptr_t) handle;
    const uint32_t n_langs = tinylid_num_languages(m);
    if (n_langs == 0 || n_langs > 512) {
        throw_exception(env, "java/lang/IllegalStateException", "Invalid language count");
        return NULL;
    }

    char allowed_buf[MAX_LANG_ARG_BYTES];
    int has_allowed = copy_utf8_arg(env, allowed_utf8, allowed_buf, sizeof(allowed_buf));
    if (has_allowed < 0) return NULL;

    float *floats = copy_pcm_to_float(env, pcm, count, MAX_LID_SAMPLES);
    if (floats == NULL) return NULL;

    float *probs = (float *) calloc(n_langs, sizeof(float));
    if (probs == NULL) {
        free(floats);
        throw_exception(env, "java/lang/OutOfMemoryError", "Unable to allocate LID probabilities");
        return NULL;
    }

    int32_t rc = tinylid_predict(m, floats, (size_t) count, 16000, exact ? 1 : 0, probs);
    free(floats);
    if (rc != 0) {
        free(probs);
        __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "tinylid_predict returned %d", rc);
        return NULL;
    }

    if (has_allowed > 0) {
        int32_t rrc = tinylid_restrict(m, probs, allowed_buf, probs);
        if (rrc != 0) {
            free(probs);
            __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "tinylid_restrict returned %d", rrc);
            return NULL;
        }
    }

    jfloatArray out = (*env)->NewFloatArray(env, (jsize) n_langs);
    if (out != NULL && !(*env)->ExceptionCheck(env)) {
        (*env)->SetFloatArrayRegion(env, out, 0, (jsize) n_langs, probs);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->DeleteLocalRef(env, out);
            out = NULL;
        }
    }
    free(probs);
    return out;
}
