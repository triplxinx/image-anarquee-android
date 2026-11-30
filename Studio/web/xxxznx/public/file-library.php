<?php
declare(strict_types=1);

function fileLibraryRoot(string $webRoot): ?string {
    $configured = getenv('XXXINK_LARGE_FILES_DIR');
    if (!$configured) return null;
    $root = realpath($configured);
    // Keep this hand-curated export outside both the document root and private application data.
    global $dir;
    foreach ([$webRoot, $dir] as $restricted) {
        if (!$root || $root === $restricted || str_starts_with($root, $restricted.DIRECTORY_SEPARATOR)
            || str_starts_with($restricted, rtrim($root, DIRECTORY_SEPARATOR).DIRECTORY_SEPARATOR)) return null;
    }
    return is_dir($root) && is_readable($root) ? $root : null;
}

function fileLibraryType(string $name): ?string {
    if ($name === '' || $name[0] === '.' || strlen($name) > 255 || str_contains($name, '/')
        || str_contains($name, chr(92)) || preg_match('/[[:cntrl:]]/', $name)) return null;
    return [
        'mp4' => 'video/mp4', 'webm' => 'video/webm', 'mp3' => 'audio/mpeg', 'wav' => 'audio/wav',
        'pdf' => 'application/octet-stream', 'zip' => 'application/octet-stream', 'iso' => 'application/octet-stream',
        '7z' => 'application/octet-stream', 'tar' => 'application/octet-stream', 'gz' => 'application/octet-stream',
        'mkv' => 'application/octet-stream', 'mov' => 'application/octet-stream',
    ][strtolower(pathinfo($name, PATHINFO_EXTENSION))] ?? null;
}

function libraryFile(string $root, string $name): ?string {
    if (!fileLibraryType($name)) return null;
    $entry = $root.DIRECTORY_SEPARATOR.$name;
    return !is_link($entry) && is_file($entry) && is_readable($entry) ? $entry : null;
}

function fileLibraryRows(string $root, string $query): array {
    $rows = [];
    foreach (new DirectoryIterator($root) as $entry) {
        $name = $entry->getFilename();
        if (($query !== '' && stripos($name, $query) === false) || !libraryFile($root, $name)) continue;
        $rows[] = ['name' => $name, 'size' => $entry->getSize(), 'mime' => fileLibraryType($name)];
    }
    usort($rows, fn($left, $right) => strnatcasecmp($left['name'], $right['name']));
    return $rows;
}

/** Serves a single byte range. HTTP clients can request subsequent ranges to resume. */
function streamArchiveFile(string $path, string $mime, ?string $downloadName = null): never {
    $method = $_SERVER['REQUEST_METHOD'] ?? 'GET';
    if ($method !== 'GET' && $method !== 'HEAD') {
        header('Allow: GET, HEAD');
        fail('Method unavailable', 405);
    }
    $stream = fopen($path, 'rb');
    if ($stream === false) fail('Missing file', 404);
    $size = fstat($stream)['size'];
    $start = 0;
    $end = $size - 1;
    $range = $method === 'GET' && !isset($_SERVER['HTTP_IF_RANGE']) ? ($_SERVER['HTTP_RANGE'] ?? null) : null;
    if ($range !== null) {
        $valid = $size > 0 && preg_match('/^bytes=(\d*)-(\d*)$/D', $range, $parts) && ($parts[1] !== '' || $parts[2] !== '');
        if ($valid) {
            if ($parts[1] === '') {
                $tail = (int)$parts[2];
                $start = max(0, $size - $tail);
            } else {
                $start = (int)$parts[1];
                if ($parts[2] !== '') $end = min($end, (int)$parts[2]);
            }
            $valid = $start <= $end;
        }
        if (!$valid) {
            fclose($stream);
            http_response_code(416);
            header("Content-Range: bytes */$size");
            header('Accept-Ranges: bytes');
            header('Content-Length: 0');
            exit;
        }
        http_response_code(206);
        header("Content-Range: bytes $start-$end/$size");
    }
    $remaining = $end - $start + 1;
    header('Content-Type: '.$mime);
    header('Accept-Ranges: bytes');
    header('Cache-Control: private, no-store, no-transform');
    header('Content-Length: '.$remaining);
    if ($downloadName !== null) {
        $ascii = preg_replace('/[^A-Za-z0-9._-]/', '_', $downloadName);
        header('Content-Disposition: attachment; filename="'.$ascii.'"; filename*=UTF-8\'\''.rawurlencode($downloadName));
    }
    if (session_status() === PHP_SESSION_ACTIVE) session_write_close();
    if ($method === 'GET' && $remaining > 0 && fseek($stream, $start) === 0) {
        while (ob_get_level() > 0 && @ob_end_clean()) {}
        while ($remaining > 0 && !connection_aborted()) {
            $chunk = fread($stream, min(65536, $remaining));
            if ($chunk === false || $chunk === '') break;
            echo $chunk;
            $remaining -= strlen($chunk);
            flush();
        }
    }
    fclose($stream);
    exit;
}
