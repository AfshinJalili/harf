//! Runs an engine over a list of recordings and writes what it heard.
//!
//! harf-bench run <clips.tsv> <engine> <out.jsonl> [languages] [limit]
//!   clips.tsv: id, WAV file, language, what was said (tab-separated)
//!   engine: local (as a dictation, streamed), local-file (the whole recording at once),
//!           gemini, gemini-raw (without cleanup), gemini-batch
//! harf-bench score <clips.tsv> <out.jsonl>...

use std::collections::HashMap;
use std::io::Write;
use std::sync::Arc;
use std::time::{Duration, Instant};

use harf_core::engine::{Error, Heard, Job, gemini, local};
use harf_core::metrics::{Score, cer, wer};
use harf_core::settings::Settings;
use serde_json::{Value, json};

struct Clip {
    id: String,
    wav: String,
    lang: String,
    said: String,
}

fn clips(path: &str) -> Vec<Clip> {
    let text = std::fs::read_to_string(path).expect("the clips file");
    let row = |l: &str| {
        let mut f = l.split('\t').map(str::to_owned);
        Some(Clip { id: f.next()?, wav: f.next()?, lang: f.next()?, said: f.next()? })
    };
    text.lines().filter_map(row).collect()
}

fn run(engine: &str, job: &Job, cache: &local::Cache, pcm: &[i16]) -> (Result<Heard, Error>, Duration) {
    let quiet: harf_core::engine::OnUpdate = Arc::new(|_| {});
    let seconds = pcm.len() as u64 / 16_000;
    let live = |l: harf_core::engine::Live, pace: bool| {
        let start = Instant::now();
        for (i, chunk) in pcm.chunks(320).enumerate() {
            l.push(chunk);
            if pace {
                std::thread::sleep((start + Duration::from_millis(20) * (i as u32 + 1)).saturating_duration_since(Instant::now()));
            }
        }
        // The time that counts is what you wait after letting go of the key.
        let end = Instant::now();
        let r = l.finish(Duration::from_secs(60 + seconds));
        (r, end.elapsed())
    };
    match engine {
        "local" | "accurate" => live(local::start(cache, job.clone(), quiet), true),
        "local-file" | "accurate-file" => {
            let t = Instant::now();
            (local::file(cache, job, pcm), t.elapsed())
        }
        "gemini" | "gemini-raw" | "gemini-accurate" | "gemini-raw-accurate" => live(gemini::start(cache, job.clone(), quiet), true),
        "gemini-batch" => {
            let t = Instant::now();
            let agent = gemini::agent(Duration::from_secs(30));
            (gemini::batch(&agent, job, job.key.as_deref().unwrap_or_default(), pcm), t.elapsed())
        }
        other => panic!("no engine called {other}"),
    }
}

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let arg = |i: usize| args.get(i).map(String::as_str);
    match arg(0) {
        Some(harf_core::engine::big::COMMAND) => harf_core::engine::big::serve(),
        Some("run") => {
            let (list, engine, out) = (arg(1).expect("clips.tsv"), arg(2).expect("engine"), arg(3).expect("out.jsonl"));
            let mut settings = Settings { cleanup: !engine.starts_with("gemini-raw"), window_context: false, ..Default::default() };
            settings.accurate = engine.contains("accurate");
            settings.languages = arg(4).unwrap_or("en,fa").split(',').map(str::to_owned).collect();
            // Another model than the app's own, to compare them.
            if let Ok(model) = std::env::var("BENCH_TRANSCRIBE_MODEL") {
                settings.transcribe_model = model;
            }
            if let Ok(model) = std::env::var("BENCH_CLEANUP_MODEL") {
                settings.cleanup_models = vec![model];
            }
            let job = Job { settings, key: harf_core::settings::api_key(), ..Default::default() };
            let limit = arg(5).and_then(|n| n.parse().ok()).unwrap_or(usize::MAX);
            // Goes on where it stopped.
            let done: Vec<String> = std::fs::read_to_string(out)
                .unwrap_or_default()
                .lines()
                .filter_map(|l| serde_json::from_str::<Value>(l).ok())
                .filter_map(|v| v["id"].as_str().map(str::to_owned))
                .collect();
            let mut file = std::fs::OpenOptions::new().create(true).append(true).open(out).expect("out.jsonl");
            let cache = local::Cache::default();
            let todo: Vec<Clip> = clips(list).into_iter().take(limit).filter(|c| !done.contains(&c.id)).collect();
            // A live session sends 45 kB a second: on a slow line run them one by one.
            let streams = std::env::var("BENCH_STREAMS").ok().and_then(|n| n.parse().ok()).unwrap_or(if engine.starts_with("gemini") {
                4
            } else {
                1
            });
            if engine == "local" {
                let _ = cache.get(&job.settings.languages);
            }
            let next = std::sync::Mutex::new(todo.iter());
            let (tx, rx) = std::sync::mpsc::channel();
            std::thread::scope(|s| {
                for _ in 0..streams {
                    let (next, tx, job, cache) = (&next, tx.clone(), &job, &cache);
                    s.spawn(move || {
                        loop {
                            let Some(c) = next.lock().unwrap().next() else { return };
                            let pcm = harf_core::audio::read_wav(&std::fs::read(&c.wav).expect("the WAV")).expect("a WAV");
                            let (r, took) = run(engine, job, cache, &pcm);
                            // As the app writes it.
                            let r = r.map(|h| Heard { text: harf_core::tidy::tidy(&h.text, &job.settings, &job.words, h.cleaned), ..h });
                            let secs = pcm.len() as f64 / 16_000.0;
                            let row = match r {
                                Ok(h) => json!({"id": c.id, "text": h.text, "raw": h.raw, "lang": h.lang, "ms": took.as_millis() as u64, "secs": secs}),
                                Err(e) => json!({"id": c.id, "text": "", "error": e.to_string(), "ms": took.as_millis() as u64, "secs": secs}),
                            };
                            let _ = tx.send(row);
                        }
                    });
                }
                drop(tx);
                for (i, row) in rx.iter().enumerate() {
                    writeln!(file, "{row}").expect("write");
                    if (i + 1) % 20 == 0 {
                        eprintln!("{}/{}", i + 1, todo.len());
                    }
                }
            });
        }
        // What Harf makes of another engine's Persian.
        Some("persian") => {
            for line in std::io::stdin().lines().map_while(Result::ok) {
                let mut row: Value = serde_json::from_str(&line).expect("a row of JSON");
                row["text"] = harf_core::persian::written(row["text"].as_str().unwrap_or_default()).into();
                println!("{row}");
            }
        }
        // Only the online cleanup, over texts from standard input.
        Some("clean") => {
            let settings = Settings { window_context: false, languages: vec!["fa".into(), "en".into()], ..Default::default() };
            let job = Job { settings, key: harf_core::settings::api_key(), ..Default::default() };
            let agent = gemini::agent(Duration::from_secs(10));
            for line in std::io::stdin().lines().map_while(Result::ok) {
                let mut row: Value = serde_json::from_str(&line).expect("a row of JSON");
                let raw = row["text"].as_str().unwrap_or_default().to_owned();
                let t = Instant::now();
                match gemini::clean(&agent, &job, job.key.as_deref().unwrap_or_default(), &raw) {
                    Some(text) => row["text"] = harf_core::tidy::tidy(&text, &job.settings, &[], true).into(),
                    None => row["not_cleaned"] = true.into(),
                }
                row["ms"] = (t.elapsed().as_millis() as u64).into();
                // The free tier takes some fifteen a minute.
                std::thread::sleep(Duration::from_millis(4500).saturating_sub(t.elapsed()));
                println!("{row}");
            }
        }
        // Three results put to the vote: the first one counts where nobody agrees.
        Some("vote") => {
            let read = |i: usize| -> Vec<Value> {
                let file = std::fs::read_to_string(arg(i).expect("three results")).expect("a file");
                file.lines().filter_map(|l| serde_json::from_str(l).ok()).collect()
            };
            let (second, third) = (read(2), read(3));
            for mut row in read(1) {
                let of = |all: &[Value]| all.iter().find(|r| r["id"] == row["id"]).and_then(|r| r["text"].as_str().map(str::to_owned));
                if let (Some(b), Some(c), Some(a)) = (of(&second), of(&third), row["text"].as_str()) {
                    row["text"] = harf_core::engine::vote::vote(a, &b, &c).into();
                }
                println!("{row}");
            }
        }
        Some("score") => {
            let clips: HashMap<String, Clip> = clips(arg(1).expect("clips.tsv")).into_iter().map(|c| (c.id.clone(), c)).collect();
            println!(
                "{:<28} {:<5} {:>5} {:>7} {:>7} {:>8} {:>8} {:>7} {:>6}",
                "file", "lang", "clips", "WER", "CER", "wait p50", "wait p95", "x real", "errors"
            );
            for file in &args[2..] {
                let rows: Vec<Value> =
                    std::fs::read_to_string(file).expect(file).lines().filter_map(|l| serde_json::from_str(l).ok()).collect();
                let mut langs: Vec<String> = rows.iter().filter_map(|r| clips.get(r["id"].as_str()?)).map(|c| c.lang.clone()).collect();
                langs.sort();
                langs.dedup();
                for lang in langs {
                    let (mut w, mut c, mut ms, mut secs, mut bad) = (Score::default(), Score::default(), Vec::new(), 0.0, 0);
                    for r in &rows {
                        let Some(clip) = r["id"].as_str().and_then(|i| clips.get(i)).filter(|c| c.lang == lang) else { continue };
                        let heard = r["text"].as_str().unwrap_or_default();
                        w = w + wer(&clip.said, heard);
                        c = c + cer(&clip.said, heard);
                        ms.push(r["ms"].as_u64().unwrap_or(0));
                        secs += r["secs"].as_f64().unwrap_or(0.0);
                        bad += usize::from(r["error"].is_string());
                    }
                    ms.sort_unstable();
                    let at = |q: usize| ms[(ms.len() - 1) * q / 100];
                    let name = file.rsplit('/').next().unwrap_or(file).trim_end_matches(".jsonl");
                    println!(
                        "{name:<28} {lang:<5} {:>5} {:>6.2}% {:>6.2}% {:>5} ms {:>5} ms {:>6.0}x {bad:>6}",
                        ms.len(),
                        w.rate() * 100.0,
                        c.rate() * 100.0,
                        at(50),
                        at(95),
                        secs * 1000.0 / ms.iter().sum::<u64>().max(1) as f64
                    );
                }
            }
        }
        _ => eprintln!(
            "usage: harf-bench run <clips.tsv> <engine> <out.jsonl> [languages] [limit]\n       harf-bench score <clips.tsv> <out.jsonl>..."
        ),
    }
}
