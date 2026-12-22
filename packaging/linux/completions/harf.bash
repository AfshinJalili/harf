_harf() {
  local cur=${COMP_WORDS[COMP_CWORD]} prev=${COMP_WORDS[COMP_CWORD-1]}
  case ${COMP_WORDS[1]} in
    history) [[ $COMP_CWORD == 2 ]] && COMPREPLY=($(compgen -W "show copy paste retry delete clear" -- "$cur"))
             [[ $COMP_CWORD == 3 ]] && COMPREPLY=($(compgen -W "$(harf history 2>/dev/null | cut -d' ' -f1)" -- "$cur")); return ;;
    words) [[ $COMP_CWORD == 2 ]] && COMPREPLY=($(compgen -W "add remove" -- "$cur")); return ;;
    models) [[ $COMP_CWORD == 2 ]] && COMPREPLY=($(compgen -W "get remove" -- "$cur")); return ;;
    settings) [[ $COMP_CWORD == 2 ]] && COMPREPLY=($(compgen -W "$(harf settings 2>/dev/null | cut -d' ' -f1)" -- "$cur")); return ;;
    show) COMPREPLY=($(compgen -W "home history words speech text keys general about" -- "$cur")); return ;;
    transcribe) COMPREPLY=($(compgen -W "--local --online --json" -- "$cur") $(compgen -f -X '!*.wav' -- "$cur")); return ;;
  esac
  [[ $COMP_CWORD == 1 ]] && COMPREPLY=($(compgen -W "toggle start stop cancel paste-last panel history words transcribe settings models key doctor status show quit version help" -- "$cur"))
}
complete -o filenames -F _harf harf
