#!/usr/bin/env bash
set -euo pipefail
umask 077
state="$HOME/.local/share/foundry-exp"
workspace="$HOME/storage/shared/Documents/DigitalFoundry"
jobs="$state/jobs"
site="$state/site"
self="$state/workbench.sh"
tunnel="$HOME/.config/777-foundry-exp"
origin=http://127.0.0.1:8788
preview=http://127.0.0.1:8789
public=https://777.xxxink.xyz # Read-only production health probe
export OMP_THREAD_LIMIT=1 MAGICK_THREAD_LIMIT=1 MAGICK_MEMORY_LIMIT=256MiB MAGICK_MAP_LIMIT=320MiB MAGICK_DISK_LIMIT=512MiB

fail(){ printf '%s\n' "$*" >&2; exit 1; }
need(){ command -v "$1" >/dev/null || fail "Install the dependency pack for $1."; }
workspace_ready(){
    [[ -d "$HOME/storage/shared" ]] || fail "In Termux, run termux-setup-storage and grant access."
    mkdir -p "$workspace/input" "$workspace/output" "$jobs"
    [[ -w "$workspace/input" && -w "$workspace/output" ]] || fail "Termux cannot write Documents/DigitalFoundry."
}
job_id(){ [[ "$1" =~ ^[a-f0-9]{16}$ ]] || fail "Invalid job ID."; }
write(){ printf '%s\n' "$2" > "$1.tmp"; mv -f "$1.tmp" "$1"; }
session(){ tmux has-session -t "=$1" 2>/dev/null; }
profile(){
    local capacity temperature
    capacity=$(cat /sys/class/power_supply/battery/capacity 2>/dev/null || true)
    temperature=$(cat /sys/class/power_supply/battery/temp 2>/dev/null || true)
    if [[ "${capacity:-}" =~ ^[0-9]{1,3}$ ]] && (( 10#$capacity < 20 )); then
        printf 'Battery below 20%%\n'; return 1
    fi
    if [[ "${temperature:-}" =~ ^[0-9]{1,4}$ ]] && (( 10#$temperature >= 440 )); then
        printf 'Battery temperature at or above 44°C\n'; return 1
    fi
    if [[ -z "$capacity" && -z "$temperature" ]] && command -v termux-battery-status >/dev/null; then
        local report
        report=$(timeout 4 termux-battery-status 2>/dev/null || true)
        if [[ $report =~ \"percentage\"[[:space:]]*:[[:space:]]*([0-9]{1,3}) ]] && (( ${BASH_REMATCH[1]} < 20 )); then
            printf 'Battery below 20%%\n'; return 1
        fi
        if [[ $report =~ \"temperature\"[[:space:]]*:[[:space:]]*([0-9]{1,3}) ]] && (( ${BASH_REMATCH[1]} >= 44 )); then
            printf 'Battery temperature at or above 44°C\n'; return 1
        fi
    fi
}
space(){
    local free
    free=$(df -Pk "$workspace" | awk 'END { print $4 }')
    [[ "$free" =~ ^[0-9]+$ ]] && (( free >= 786432 ))
}
boot_worker(){
    need tmux
    session foundry-exp-queue && return 0
    printf -v worker_command '%q %q worker' "$BASH" "$self"
    tmux new-session -d -s foundry-exp-queue "$worker_command" 2>/dev/null || session foundry-exp-queue
}
submit(){
    local id="${1:-}" type="${2:-}" key="${3:-}"
    job_id "$id"
    case "$type" in video|poster|images|ocr|scan|backup) ;; *) fail "Unsupported job type.";; esac
    if [[ "$type" == backup ]]; then
        [[ "$key" =~ ^[A-Za-z0-9][A-Za-z0-9_-]{0,39}$ ]] || fail "Invalid rclone remote name."
    else
        [[ "$key" =~ ^[a-f0-9]{16}\.(mp4|mov|mkv|webm|m4v|png|jpg|jpeg|webp|tif|tiff|pdf)(,[a-f0-9]{16}\.(png|jpg|jpeg|webp|tif|tiff)){0,19}$ ]] || fail "Invalid input selection."
        [[ "$type" == images || "$key" != *,* ]] || fail "Choose one input."
    fi
    workspace_ready
    space || fail "Keep at least 768 MiB free in the shared workspace."
    local dir="$jobs/$id"
    if mkdir "$dir" 2>/dev/null; then
        write "$dir/recipe" "$type"
        write "$dir/input" "$key"
        write "$dir/status" queued
    elif [[ "$(cat "$dir/recipe" 2>/dev/null)" != "$type" || "$(cat "$dir/input" 2>/dev/null)" != "$key" ]]; then
        fail "Job ID already exists."
    fi
    boot_worker || fail "Job saved. Open Queue and select Resume."
    printf 'QUEUED %s\n' "$id"
}
run_job(){
    local id="$1" type="$2" key="$3" staging="$4"
    if [[ "$type" == backup ]]; then
        need rclone
        rclone listremotes | grep -Fxq "$key:" || fail "Configure this remote with rclone config in Termux."
        rclone copy "$workspace/output" "$key:DigitalFoundry/output" --transfers 1 --checkers 1 --bwlimit 8M --exclude "/.stage-*/**" --immutable
        return
    fi
    local files mime max=536870912 path entry total=0
    [[ "$type" == video || "$type" == poster ]] && max=4294967296
    IFS=, read -ra files <<< "$key"
    local inputs=()
    for entry in "${files[@]}"; do
        path="$workspace/input/$entry"
        [[ -f "$path" && ! -L "$path" ]] || fail "Input file is missing from the shared workspace."
        total=$((total+$(stat -c %s -- "$path")))
        (( total <= max )) || fail "Input exceeds the size limit."
        inputs+=("$path")
    done
    case "$type" in
        video|poster)
            need ffmpeg
            if [[ "$type" == video ]]; then
                ffmpeg -hide_banner -loglevel warning -nostdin -n -protocol_whitelist file,pipe -threads 1 \
                    -i "${inputs[0]}" -map 0:v:0 -map '0:a:0?' -filter_threads 1 \
                    -vf "scale=w='min(1920,iw)':h=-2" -c:v libx264 -preset fast -crf 23 -threads 1 \
                    -c:a aac -b:a 128k -movflags +faststart "$staging/video.mp4"
                path="$staging/video.mp4"
            else path="${inputs[0]}"; fi
            ffmpeg -hide_banner -loglevel warning -nostdin -n -protocol_whitelist file,pipe -threads 1 \
                -i "$path" -filter_threads 1 -vf "thumbnail=8,scale=w='min(1280,iw)':h=-2" \
                -frames:v 1 -threads 1 "$staging/poster.jpg"
            ;;
        images)
            need magick
            local n=0
            for path in "${inputs[@]}"; do
                case "$path" in *.jpg|*.jpeg) mime=JPEG;; *.png) mime=PNG;; *.webp) mime=WEBP;;
                    *.tif|*.tiff) mime=TIFF;; *) fail "Choose JPEG, PNG, WebP, or TIFF.";; esac
                n=$((n+1))
                magick -limit thread 1 -limit area 32MP -limit width 12000 -limit height 12000 \
                    "$mime:$path[0]" -auto-orient -strip -colorspace sRGB -resize '2400x2400>' \
                    -background white -alpha remove -quality 91 "$staging/image-$n.jpg"
                space || fail "Storage reserve reached."
            done
            ;;
        scan)
            need magick;need tesseract
            case "${inputs[0]}" in *.jpg|*.jpeg) mime=JPEG;; *.png) mime=PNG;; *.webp) mime=WEBP;;
                *.tif|*.tiff) mime=TIFF;; *) fail "Choose a document image.";; esac
            magick -limit thread 1 -limit area 32MP -limit width 12000 -limit height 12000                 "$mime:${inputs[0]}[0]" -auto-orient -strip -resize '2400x2400>'                 -background white -alpha remove -colorspace gray -contrast-stretch '1%x1%' "$staging/clean.png"
            tesseract "$staging/clean.png" "$staging/document" -l eng pdf txt
            ;;
        ocr)
            need tesseract
            case "${inputs[0]}" in
                *.pdf)
                    need pdftoppm
                    need pdfinfo
                    need pdfunite
                    local pages
                    pages=$(pdfinfo "${inputs[0]}" | awk '/^Pages:/ {print $2}')
                    [[ "$pages" =~ ^[0-9]+$ ]] && (( pages<=30 )) || fail "Split PDF documents to 30 pages or fewer."
                    pdftoppm -scale-to 2400 -png "${inputs[0]}" "$staging/page"
                    local page_pdfs=() page_output
                    for path in "$staging"/page-*.png; do
                        page_output="${path%.png}"
                        tesseract "$path" "$page_output" -l eng pdf txt
                        cat "$page_output.txt" >> "$staging/document.txt"
                        printf '\n\f\n' >> "$staging/document.txt"
                        page_pdfs+=("$page_output.pdf")
                        rm -f "$path" "$page_output.txt"
                        space || fail "Storage reserve reached."
                    done
                    if (( pages==1 )); then
                        mv "${page_pdfs[0]}" "$staging/document.pdf"
                    else
                        pdfunite "${page_pdfs[@]}" "$staging/document.pdf"
                        rm -f "${page_pdfs[@]}"
                    fi
                    printf 'Source pages: %s\n' "$pages" > "$staging/document-info.txt"
                    ;;
                *.jpg|*.jpeg|*.png|*.webp|*.tif|*.tiff)
                    tesseract "${inputs[0]}" "$staging/document" -l eng pdf txt;;
                *) fail "Choose a PDF or image for OCR.";;
            esac
            ;;
    esac
    if [[ -f "$staging/document.txt" ]]; then
        printf 'OCR words: %s\n' "$(wc -w < "$staging/document.txt")" >> "$staging/document-info.txt"
    fi
}
worker(){
    workspace_ready
    need flock
    need setsid
    exec 9>"$state/worker.lock"
    flock -n 9 || exit 0
    local dir id rc hold staging pid result recipe
    for dir in "$jobs"/*; do
        [[ -f "$dir/status" ]] || continue
        if [[ "$(cat "$dir/status")" == running ]]; then
            write "$dir/status" interrupted
            rm -f "$dir/pid"
        fi
        [[ ! -d "$dir/run" ]] || rmdir "$dir/run"
    done
    while :; do
        local worked=0
        [[ ! -e "$state/paused" ]] || { sleep 5; continue; }
        for dir in "$jobs"/*; do
            [[ -f "$dir/status" && "$(cat "$dir/status")" == queued ]] || continue
            id="${dir##*/}"
            job_id "$id"
            if ! hold=$(profile); then write "$state/hold" "$hold"; break; fi
            rm -f "$state/hold"
            mkdir "$dir/run" || continue
            if [[ -e "$dir/cancel" ]]; then write "$dir/status" canceled; rmdir "$dir/run"; continue; fi
            staging="$workspace/output/.stage-$id"
            rm -rf -- "$staging"
            if ! mkdir -p "$staging"; then write "$dir/status" failed;rmdir "$dir/run";continue;fi
            recipe=$(cat "$dir/recipe")
            write "$dir/status" running
            (
                exec 9>&-
                ulimit -f 2097152
                exec setsid nice -n 12 timeout --foreground -k 10 7200 "$BASH" "$self" run "$id" "$recipe" "$(cat "$dir/input")" "$staging"
            ) > "$dir/log" 2>&1 &
            pid=$!
            write "$dir/pid" "$pid"
            local canceled=0
            while kill -0 "$pid" 2>/dev/null; do
                if [[ -e "$dir/cancel" ]]; then
                    canceled=1;kill -TERM -- "-$pid" 2>/dev/null || kill -TERM "$pid" 2>/dev/null || true
                    sleep 2
                    kill -KILL -- "-$pid" 2>/dev/null || true
                    break
                fi
                if ! hold=$(profile); then
                    write "$state/hold" "$hold";canceled=2
                    kill -TERM -- "-$pid" 2>/dev/null || kill -TERM "$pid" 2>/dev/null || true
                    sleep 2
                    kill -KILL -- "-$pid" 2>/dev/null || true
                    break
                fi
                if ! space >/dev/null 2>&1; then
                    canceled=3;kill -TERM -- "-$pid" 2>/dev/null || kill -TERM "$pid" 2>/dev/null || true
                    sleep 2
                    kill -KILL -- "-$pid" 2>/dev/null || true
                    break
                fi
                if [[ ! -e "$state/balanced" && "$recipe" != backup ]]; then
                    sleep 1
                    if kill -STOP -- "-$pid" 2>/dev/null; then
                        sleep 1
                        kill -CONT -- "-$pid" 2>/dev/null || true
                    fi
                else sleep 2; fi
            done
            if wait "$pid"; then rc=0; else rc=$?; fi
            rm -f "$dir/pid"
            if [[ "$canceled" == 1 || -e "$dir/cancel" ]]; then result=canceled
            elif [[ "$canceled" == 2 ]]; then result=interrupted
            elif [[ "$canceled" == 3 ]]; then printf 'Storage reserve reached.\n' >> "$dir/log";result=failed
            elif (( rc==0 )); then
                if [[ "$(cat "$dir/recipe")" == backup ]] || mv -T "$staging" "$workspace/output/$id"; then
                    result=done
                else result=failed; fi
            else result=failed; fi
            rm -rf -- "$staging"
            write "$dir/status" "$result";rmdir "$dir/run"
            worked=1
            [[ ! -e "$state/paused" ]] || break
        done
        if (( worked==0 )); then sleep 4; fi
    done
}
queue(){
    [[ ! -e "$state/paused" ]] || printf 'Queue paused\n'
    [[ ! -s "$state/hold" ]] || cat "$state/hold"
    local dir status
    find "$jobs" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -r | head -n 35 |
        while IFS= read -r dir; do
            [[ -f "$dir/status" ]] || continue
            status=$(cat "$dir/status")
            if [[ "$status" == queued && -e "$dir/cancel" ]]; then status=cancel_requested; fi
            printf '%s  %-9s %s\n' "${dir##*/}" "$(cat "$dir/recipe")" "$status"
        done || true
}
retry(){
    local id="$1" dir status
    job_id "$id";dir="$jobs/$id"
    status=$(cat "$dir/status")
    case "$status" in failed|canceled|interrupted) ;;
        *) fail "Only failed, interrupted, or canceled jobs can be retried.";; esac
    [[ ! -e "$dir/run" ]] || fail "Wait for the original worker to release this job."
    rm -f "$dir/cancel"
    write "$dir/status" queued
    boot_worker
}
probe(){
    need curl
    curl --fail --silent --show-error --max-time 10 --output /dev/null \
        --write-out 'HTTP %{http_code} · %{time_total}s\n' "$1"
}
tunnel_start(){
    need tmux;need cloudflared;need curl
    curl --fail --silent --show-error --retry 4 --retry-connrefused --retry-delay 1 --max-time 3          --output /dev/null "$origin"
    [[ -s "$tunnel/tunnel.token" ]] || fail "Save your connector token to ~/.config/777-foundry-exp/tunnel.token in Termux."
    chmod 600 "$tunnel/tunnel.token"
    session 777-foundry-exp && { printf 'The dedicated tunnel is already running.\n'; return; }
    local launch
    printf -v launch 'exec cloudflared tunnel --no-autoupdate --loglevel info run --token-file %q >> %q 2>&1' \
        "$tunnel/tunnel.token" "$state/tunnel.log"
    tmux new-session -d -s 777-foundry-exp "$launch"
    printf 'Tunnel start requested. Run the public HTTPS check to verify exposure.\n'
}
site_install(){
    local digest="$1" stage bundle actual
    [[ "$digest" =~ ^[a-f0-9]{64}$ ]] || fail "Missing bundled website fingerprint."
    need unzip
    workspace_ready
    [[ ! -e "$site" ]] || fail "The private PHP checkout already exists."
    bundle="$workspace/input/xxxink-bundled.zip"
    [[ -f "$bundle" && ! -L "$bundle" ]] || fail "Stage the bundled site from Android first."
    stage=$(mktemp -d "$state/site.XXXXXXXX")
    cp "$bundle" "$stage/site.zip"
    actual=$(sha256sum "$stage/site.zip" | cut -d' ' -f1)
    if [[ "$actual" != "$digest" ]]; then rm -rf "$stage";fail "Bundled website checksum mismatch."; fi
    if ! unzip -qo "$stage/site.zip" -d "$stage/src"; then rm -rf "$stage";fail "Cannot unpack PHP site."; fi
    [[ -f "$stage/src/public/index.php" ]] || { rm -rf "$stage";fail "Bundled PHP entrypoint is missing."; }
    if ! mv -T -n "$stage/src" "$site" || [[ -d "$stage/src" ]]; then
        rm -rf "$stage";fail "The private PHP checkout already exists."
    fi
    rm -rf "$stage"
    printf 'Full XXX!NK PHP site staged in %s\n' "$site"
}
site_start(){
    need php;need tmux
    [[ -f "$site/public/index.php" ]] || fail "Install the bundled PHP site first."
    [[ -f "$state/php-router.php" ]] || fail "Reopen the Termux workbench to install the private PHP router."
    mkdir -p "$state/php-data"
    session foundry-exp-php && { printf 'PHP preview is already running on %s\n' "$preview"; return; }
    local launch
    printf -v launch 'exec env XXXINK_DATA=%q php -S 127.0.0.1:8789 -t %q %q >> %q 2>&1' \
        "$state/php-data" "$site/public" "$state/php-router.php" "$state/php.log"
    tmux new-session -d -s foundry-exp-php "$launch"
    printf 'PHP preview requested on %s\n' "$preview"
}
git_site(){
    need git
    [[ -f "$site/public/index.php" ]] || fail "Install the bundled PHP site first."
    cd "$site"
    case "$1" in
        git-init)
            [[ -d .git ]] || git init
            printf '/private/\n' > .git/info/exclude
            git status --short;;
        git-status) git status --short;;
        git-diff) git --no-pager diff --stat;git --no-pager diff --cached --stat;;
        git-log) git --no-pager log -n 12 --oneline;;
        git-commit)
            git config user.name >/dev/null && git config user.email >/dev/null ||
                fail "Set the Termux Git user.name and user.email first."
            git add -- public
            git -c core.hooksPath=/dev/null commit -m 'Snapshot XXX!NK website';;
    esac
}

foundry_snapshot(){
    local filename="$1" digest="$2" branch="$3" revision="$4" stage repo parent tree commit existing
    [[ "$filename" =~ ^[a-f0-9]{16}\.zip$ && "$digest" =~ ^[a-f0-9]{64}$ &&
       "$branch" =~ ^[a-z][a-z0-9-]{0,31}$ && "$revision" =~ ^[a-f0-9]{64}$ ]] || fail "Invalid Foundry snapshot."
    need git;need unzip;need flock
    workspace_ready
    repo="$state/foundry-revisions.git"
    exec 8>"$state/foundry-git.lock";flock 8
    [[ -d "$repo" ]] || git init --bare "$repo" >&2
    stage=$(mktemp -d "$state/git-stage.XXXXXXXX")
    trap 'rm -rf -- "$stage"' EXIT
    [[ -f "$workspace/input/$filename" && ! -L "$workspace/input/$filename" ]] || fail "Snapshot missing."
    [[ "$(stat -c %s -- "$workspace/input/$filename")" -le 100663296 ]] || fail "Snapshot too large."
    cp "$workspace/input/$filename" "$stage/draft.zip"
    [[ "$(sha256sum "$stage/draft.zip" | cut -d ' ' -f1)" == "$digest" ]] || fail "Snapshot checksum mismatch."
    if unzip -Z1 "$stage/draft.zip" | grep -Eq '(^/|(^|/)\.[^/]|(^|/)(private|secrets|credentials|drafts|config)(/|$)|[^a-zA-Z0-9_ ./-])'; then
        fail "Snapshot has a private or unsupported filename."
    fi
    unzip -q "$stage/draft.zip" -d "$stage/source"
    [[ -f "$stage/source/index.html" ]] || fail "Missing static homepage."
    export GIT_INDEX_FILE="$stage/index"
    export GIT_AUTHOR_NAME=Foundry GIT_AUTHOR_EMAIL=foundry@localhost
    export GIT_COMMITTER_NAME=Foundry GIT_COMMITTER_EMAIL=foundry@localhost
    local ref="refs/heads/$branch"
    git --git-dir="$repo" --work-tree="$stage/source" -c core.hooksPath=/dev/null add --all -- .
    tree=$(git --git-dir="$repo" write-tree)
    parent=$(git --git-dir="$repo" rev-parse --verify "$ref" 2>/dev/null || true)
    if [[ -n "$parent" ]]; then
        existing=$(git --git-dir="$repo" rev-parse "$parent^{tree}")
        if [[ "$existing" == "$tree" ]]; then printf 'Already saved in Git: %s\n' "$parent";rm -f "$workspace/input/$filename";return;fi
        commit=$(git --git-dir="$repo" commit-tree "$tree" -p "$parent" -m "Foundry draft $revision")
    else
        commit=$(git --git-dir="$repo" commit-tree "$tree" -m "Foundry draft $revision")
        parent=0000000000000000000000000000000000000000
    fi
    git --git-dir="$repo" update-ref "$ref" "$commit" "$parent"
    rm -f "$workspace/input/$filename"
    printf 'Private Git revision: %s\n' "$commit"
}

mkdir -p "$state" "$jobs"
case "${1:-}" in
    workspace) workspace_ready;printf 'Workspace: %s\n' "$workspace";space || fail 'Keep at least 768 MiB free.';;
    install)
        case "${2:-}" in
            hosting) pkg install -y bash curl tmux cloudflared util-linux coreutils unzip;;
            video) pkg install -y bash tmux util-linux coreutils ffmpeg;;
            images) pkg install -y bash tmux util-linux coreutils imagemagick;;
            documents) pkg install -y bash tmux util-linux coreutils tesseract poppler imagemagick;;
            website) pkg install -y php git unzip tmux curl;;
            cloud) pkg install -y bash tmux util-linux coreutils rclone;;
            *) fail "Unknown dependency pack.";;
        esac;;
    check)
        for command in cloudflared curl tmux php git ffmpeg magick tesseract pdftoppm rclone flock setsid; do
            if command -v "$command" >/dev/null; then printf '%-12s ready\n' "$command";else printf '%-12s missing\n' "$command";fi
        done
        for name in 777-foundry-exp foundry-exp-php foundry-exp-queue; do
            if session "$name"; then printf '%-12s running\n' "$name";else printf '%-12s stopped\n' "$name";fi
        done
        printf 'Token file: '
        if [[ -s "$tunnel/tunnel.token" ]]; then printf 'configured\n';else printf 'missing\n';fi
        ;;
    origin) probe "$origin";;
    public) probe "$public";;
    tunnel-dir) mkdir -p "$tunnel"; printf 'Place your connector token at ~/.config/777-foundry-exp/tunnel.token\n';;
    start) tunnel_start;;
    stop) if session 777-foundry-exp; then tmux kill-session -t '=777-foundry-exp';fi;printf 'Dedicated tunnel stopped.\n';;
    restart) probe "$origin";if session 777-foundry-exp; then tmux kill-session -t '=777-foundry-exp';fi;tunnel_start;;
    tunnel-log|php-log) case "$1" in tunnel-log) log=tunnel;; *) log=php;; esac;tail -n 60 "$state/$log.log";;
    php-install) site_install "${2:-}";;
    php-start) site_start;;
    php-probe) probe "$preview";;
    php-stop) if session foundry-exp-php; then tmux kill-session -t '=foundry-exp-php';fi;printf 'PHP preview stopped.\n';;
    git-init|git-status|git-diff|git-log|git-commit) git_site "$1";;
    foundry-snapshot) [[ "$#" == 5 ]] || fail "Missing snapshot arguments.";foundry_snapshot "$2" "$3" "$4" "$5";;
    foundry-git-log)
        [[ "$#" == 2 && "$2" =~ ^[a-z][a-z0-9-]{0,31}$ ]] || fail "Invalid branch."
        git --git-dir="$state/foundry-revisions.git" --no-pager log --oneline -n 15 "refs/heads/$2";;
    submit) submit "${2:-}" "${3:-}" "${4:-}";;
    worker) worker;;
    run) run_job "${2:-}" "${3:-}" "${4:-}" "${5:-}";;
    queue) queue;;
    eco) rm -f "$state/balanced";printf 'Eco throttle enabled for processing jobs.\n';;
    balanced) touch "$state/balanced";printf 'Balanced mode enabled with one processing job at a time.\n';;
    thermal-hold)
        touch "$state/paused"
        for dir in "$jobs"/*; do
            if [[ -f "$dir/status" && "$(cat "$dir/status")" == running ]]; then
                touch "$dir/cancel"
            fi
        done
        printf 'Queue paused for Android thermal protection. Resume when the phone cools.\n';;
    pause) touch "$state/paused";printf 'Queue paused after the current job.\n';;
    resume) rm -f "$state/paused";boot_worker;printf 'Queue resumed.\n';;
    cancel)
        job_id "${2:-}";dir="$jobs/$2";[[ -f "$dir/status" ]] || fail "Unknown job."
        case "$(cat "$dir/status")" in queued|running) touch "$dir/cancel";printf 'Cancellation requested.\n';;
            *) fail "Only queued or running jobs can be canceled.";;esac;;
    retry) retry "${2:-}";;
    job-log) job_id "${2:-}";tail -n 60 "$jobs/$2/log";;
    remotes) need rclone;rclone listremotes;;
    *) fail "Choose a workbench task.";;
esac
