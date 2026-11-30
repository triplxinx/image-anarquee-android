<?php
declare(strict_types=1);
$root = realpath((string) $_SERVER['DOCUMENT_ROOT']);
$path = rawurldecode((string) parse_url($_SERVER['REQUEST_URI'], PHP_URL_PATH));
if (!$root || str_contains($path, "\0") || preg_match('~/(?:\.|\.\.|\.[^/]*)(?:/|$)~', $path)) {
    http_response_code(404);
    return;
}
if ($path === '/files' || $path === '/files/') {
    $_GET['page'] = 'files';
    require $root.'/index.php';
    return;
}
if ($path === '/studio') {
    header('Location: /studio/', true, 302);
    return;
}
if ($path === '/') {
    require $root.'/index.php';
    return;
}
if (str_ends_with($path, '/')) $path .= 'index.html';
$local = realpath($root.$path);
if ($local && str_starts_with($local, $root.DIRECTORY_SEPARATOR) && is_file($local)) {
    if (str_ends_with($local, '.php') && str_starts_with($path, '/files/')) {
        http_response_code(404);
        return;
    }
    return false;
}
http_response_code(404);
echo 'Not found.';
