<?php
declare(strict_types=1);
if (($_SERVER['HTTP_ORIGIN'] ?? '') === 'https://archive-launch-desk.internal' && ($_GET['action'] ?? '') === 'upload') {
    header('Access-Control-Allow-Origin: https://archive-launch-desk.internal');
    header('Vary: Origin');
    header('Access-Control-Allow-Headers: Authorization, Content-Type');
    header('Access-Control-Allow-Methods: POST, OPTIONS');
    if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') { http_response_code(204); exit; }
}
// Data must be outside the public document root.
$dir = getenv('XXXINK_DATA') ?: dirname(__DIR__).'/private';
$webRoot = realpath($_SERVER['DOCUMENT_ROOT'] ?? '') ?: __DIR__;
$configuredDir = realpath($dir) ?: $dir;
if ($configuredDir === $webRoot || str_starts_with($configuredDir, $webRoot.DIRECTORY_SEPARATOR)) {
    http_response_code(503);
    exit('The site document root must point to the public folder.');
}
if (!is_dir($dir) && !@mkdir($dir, 0700, true) && !is_dir($dir)) {
    http_response_code(503);
    exit('The site needs a writable private folder.');
}
$dir = realpath($dir);
if (!$dir || $dir === $webRoot || str_starts_with($dir, $webRoot.DIRECTORY_SEPARATOR) || !is_writable($dir)) {
    http_response_code(503);
    exit('The site needs a writable private folder outside the document root.');
}
if (!is_dir($dir.'/media') && !@mkdir($dir.'/media', 0700) && !is_dir($dir.'/media')) {
    http_response_code(503);
    exit('The site could not initialize private media.');
}
function xxxinkPasswordHash() {
    global $dir;
    $hash = getenv('XXXINK_PASSWORD_HASH');
    if ($hash) return $hash;
    $path = $dir.'/admin-password.hash';
    return is_readable($path) ? trim(file_get_contents($path)) : '';
}
header('X-Content-Type-Options: nosniff'); header('Referrer-Policy: no-referrer');
header("Content-Security-Policy: default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; img-src 'self' blob: data:; frame-src https://www.youtube-nocookie.com; media-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'");
session_set_cookie_params(['httponly'=>true,'secure'=>!empty($_SERVER['HTTPS'])&&$_SERVER['HTTPS']!=='off','samesite'=>'Strict']); session_start();
$_SESSION['csrf'] ??= bin2hex(random_bytes(32));
function h($s){return htmlspecialchars((string)$s,ENT_QUOTES|ENT_SUBSTITUTE,'UTF-8');}
function fail($s,$code=400){http_response_code($code);exit($s);}
require __DIR__.'/file-library.php';
$largeFiles = fileLibraryRoot($webRoot);
function archiveRows(string $path): array {
    if (!is_file($path)) return [];
    $bytes = file_get_contents($path);
    if ($bytes === false) throw new RuntimeException('Archive read failed.');
    if ($bytes === '') return []; // Older releases initialized files before their first write.
    $rows = json_decode($bytes, true, 512, JSON_THROW_ON_ERROR);
    if (!is_array($rows)) throw new RuntimeException('Invalid archive data.');
    return $rows;
}
function readRows(string $name): array {
    global $dir;
    return archiveRows($dir.'/'.$name.'.json');
}
function mutate(string $name, callable $change): void {
    global $dir;
    $path = $dir.'/'.$name.'.json';
    $lock = fopen($path.'.lock', 'c');
    if (!$lock) throw new RuntimeException('Archive lock unavailable.');
    $temp = null;
    try {
        if (!flock($lock, LOCK_EX)) throw new RuntimeException('Archive lock unavailable.');
        $json = json_encode($change(archiveRows($path)), JSON_INVALID_UTF8_SUBSTITUTE|JSON_THROW_ON_ERROR);
        $temp = tempnam($dir, 'archive-');
        if ($temp === false || file_put_contents($temp, $json) !== strlen($json) || !rename($temp, $path)) {
            throw new RuntimeException('Archive write failed.');
        }
    } finally {
        if (is_string($temp) && is_file($temp)) @unlink($temp);
        fclose($lock);
    }
}
function inputString(array $values, string $name): string {
    return is_string($values[$name] ?? null) ? $values[$name] : '';
}
function archiveId(array $values): string {
    $id = inputString($values, 'id');
    if (!preg_match('/^[a-f0-9]{64}$/D', $id)) fail('Not found', 404);
    return $id;
}
function admin(){return !empty($_SESSION['admin']);}
function csrf(){if(!hash_equals($_SESSION['csrf'],inputString($_POST, 'csrf')))fail('Invalid request',403);}
function token(){return '<input type="hidden" name="csrf" value="'.h($_SESSION['csrf']).'">';}
function redirect($p){header('Location: ?page='.$p, true,303);exit;}
if (isset($_GET['license'])) {
 require __DIR__.'/license.php';
 exit;
}
$action=inputString($_GET, 'action');
if ($action==='studio-session') {
    header('Content-Type: application/json');
    header('Cache-Control: private, no-store');
    if (!admin()) {http_response_code(401); echo '{"error":"Sign in to the XXX!NK archive first."}'; exit;}
    echo json_encode(['csrf'=>$_SESSION['csrf']], JSON_THROW_ON_ERROR);
    exit;
}
if ($action === 'file') {
    $name = inputString($_GET, 'name');
    $path = $largeFiles === null ? null : libraryFile($largeFiles, $name);
    if ($path === null) fail('File unavailable', 404);
    $mime = fileLibraryType($name);
    $download = inputString($_GET, 'download') === '1' || $mime === 'application/octet-stream';
    streamArchiveFile($path, $mime, $download ? $name : null);
}
if($action==='media'){
 $id=archiveId($_GET);$rows=readRows('assets');$a=$rows[$id]??null;if(!$a||(!$a['public']&&!admin()))fail('Not found',404);
 $path=$dir.'/media/'.$id;if(!is_file($path))fail('Missing file',404);
 if($a['kind']==='pdf'&&($_COOKIE['pdfConsent']??'')!=='1'&&!admin())fail('Accept the PDF warning first',403);
 $name = $a['kind'] === 'pdf' ? $a['title'].'.pdf' : null;
 streamArchiveFile($path, $a['mime'], $name);
}
if($action==='cover'){$id=archiveId($_GET);$a=readRows('assets')[$id]??null;if(!$a||(!$a['public']&&!admin())||!is_file($dir.'/media/'.$id.'.png'))fail('No cover',404);header('Content-Type: image/png');header('Cache-Control: private, no-store');readfile($dir.'/media/'.$id.'.png');exit;}
if($action==='catalog'){$rows=array_values(array_filter(readRows('assets'),fn($a)=>$a['public']));header('Content-Type: application/json');echo json_encode(array_slice($rows,max(0,(int)($_GET['offset']??0)),24));exit;}
if($_SERVER['REQUEST_METHOD']==='POST'){
 $studio=$action==='upload' && inputString($_POST,'source')==='studio';
 $api=$action==='upload'&&isset($_SERVER['HTTP_AUTHORIZATION'])&&getenv('XXXINK_API_TOKEN')&&hash_equals('Bearer '.getenv('XXXINK_API_TOKEN'),$_SERVER['HTTP_AUTHORIZATION']);if(!$api)csrf();
 if($action==='login'){$hash=xxxinkPasswordHash();if(!$hash||!password_verify(inputString($_POST, 'password'),$hash)){sleep(1);fail('Login failed',403);}session_regenerate_id(true);$_SESSION['csrf']=bin2hex(random_bytes(32));$_SESSION['admin']=true;redirect('admin');}
 if($action==='append'){if(time()-($_SESSION['last_append']??0)<30)fail('Wait before contributing',429);$body=trim(inputString($_POST, 'body'));if(!$body||strlen($body)>16000)fail('Contribution must be 1–16000 bytes');mutate('text',function($r)use($body){$r[]=['id'=>bin2hex(random_bytes(12)),'body'=>$body,'public'=>admin(),'time'=>gmdate('c')];return $r;});$_SESSION['last_append']=time();redirect('text');}
 if(!admin()&&!$api)fail('Login required',403);
 if($action==='logout'){session_destroy();redirect('home');}
 if($action==='upload'){
 $f=$_FILES['file']??null;if(!$f||($f['error']??null)!==UPLOAD_ERR_OK||!is_uploaded_file($f['tmp_name'])||$f['size']>100*1024*1024)fail('Upload failed or exceeds 100 MB');
 $approvedProof=inputString($_POST,'source')==='curated-proof' && inputString($_POST,'approved')==='1';
 $mime=(new finfo(FILEINFO_MIME_TYPE))->file($f['tmp_name']);$types=['image/jpeg'=>'image','image/png'=>'image','image/webp'=>'image','application/pdf'=>'pdf','video/mp4'=>'video','video/webm'=>'video','text/plain'=>'text'];$kind=$types[$mime]??null;if(!$kind)fail('Unsupported format');
 if($approvedProof && $mime!=='image/jpeg')fail('A curated proof must be a JPEG');
 $title=trim(inputString($_POST,'title'))?:pathinfo($f['name'],PATHINFO_FILENAME);$title=substr($title,0,180);$gallery=substr(trim(inputString($_POST,'gallery'))?:'General',0,100);
 if($kind==='text'){if($f['size']>200000)fail('Text too large');$body=file_get_contents($f['tmp_name']);mutate('text',function($r)use($body){$r[]=['id'=>bin2hex(random_bytes(12)),'body'=>$body,'public'=>false,'time'=>gmdate('c')];return $r;});}
 else {$id=hash_file('sha256',$f['tmp_name']);if(!is_file($dir.'/media/'.$id)&&!move_uploaded_file($f['tmp_name'],$dir.'/media/'.$id))fail('Storage failure',500);
 $cover=false;if($kind==='pdf'&&function_exists('exec')&&getenv('XXXINK_PDF_RENDER')==='1'){exec('timeout 20 pdftoppm -f 1 -l 1 -scale-to 480 -singlefile -png '.escapeshellarg($dir.'/media/'.$id).' '.escapeshellarg($dir.'/media/'.$id).' 2>/dev/null');$cover=is_file($dir.'/media/'.$id.'.png');}
 mutate('assets',function($r)use($id,$title,$gallery,$kind,$mime,$cover,$approvedProof){if(!isset($r[$id]))$r[$id]=compact('id','title','gallery','kind','mime','cover')+['public'=>false];if($approvedProof)$r[$id]['public']=true;return $r;});}
 if($api||$studio||$approvedProof){header('Content-Type: application/json');header('Cache-Control: private, no-store');$row=isset($id)?readRows('assets')[$id]??null:null;echo json_encode(['ok'=>true,'id'=>$id??null,'public'=>(bool)($row['public']??false)]);exit;}redirect('admin');}
 if($action==='publish'){ $id=archiveId($_POST);mutate('assets',function($r)use($id){if(isset($r[$id])){$r[$id]['public']=isset($_POST['approved']);$r[$id]['title']=substr(trim(inputString($_POST,'title') ?: $r[$id]['title']),0,180);$r[$id]['gallery']=substr(trim(inputString($_POST,'gallery') ?: $r[$id]['gallery']),0,100);}return $r;});redirect('admin');}
 if($action==='moderate'){mutate('text',function($r){foreach($r as &$x)if($x['id']===($_POST['id']??'')){$x['public']=isset($_POST['approved']);$x['body']=substr($_POST['body']??$x['body'],0,200000);}return $r;});redirect('admin');}
 fail('Unknown action',404);
}
$page=inputString($_GET,'page') ?: 'home';$legacy=json_decode(file_get_contents(__DIR__.'/legacy.json'),true);$assets=readRows('assets');
?><!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>XXX!NK</title><link rel="stylesheet" href="_pocket/mobile.css"><script src="_pocket/mobile.js" defer></script><style>body{background:#111;color:#eee;font:16px system-ui;margin:auto;max-width:1200px;padding:20px}a{color:#a8f49c}nav{display:flex;gap:12px;flex-wrap:wrap;border-block:1px solid #555;padding:14px 0}h1{font-size:clamp(42px,10vw,100px);color:#a8f49c;letter-spacing:-.08em;margin:0}button,input,textarea,select{font:inherit;padding:10px;background:#242424;color:white;border:1px solid #777;border-radius:5px}button{cursor:pointer}textarea{width:95%;min-height:100px}article{background:#202020;padding:12px;border-radius:8px;overflow-wrap:anywhere}img,video,iframe{width:100%;max-height:440px;object-fit:contain;border:0}iframe{aspect-ratio:16/9}.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(100%,220px),1fr));gap:14px}pre{white-space:pre-wrap}form{margin:12px 0}small{color:#bbb}.cover{position:relative;background:#343434;min-height:150px;display:grid;place-items:center}.cover strong{position:absolute;bottom:0;background:#000d;padding:8px;width:calc(100% - 16px)}dialog{max-width:520px;background:#222;color:white;border:1px solid #999}</style><a class="skip" href="#main">Skip to content</a><header><a class="action" href="?page=home">XXX!NK.</a></header>
<?php $nav = ['home'=>'Home','gallery'=>'Gallery','archive'=>'Archive','cinema'=>'Cinema','text'=>'Text','tools'=>'Tools']; if ($largeFiles !== null) $nav['files'] = 'Files'; ?>
<nav aria-label="Site navigation"><?php foreach($nav as $p=>$label): ?><a href="?page=<?=h($p)?>" <?=$page===$p?'aria-current="page"':''?>><?=h($label)?></a><?php endforeach; ?><a href="?license">Licensing</a><a href="?page=admin">Owner</a></nav>
<main id="main" tabindex="-1">
<?php if ($page === 'home'): ?>
<section class="hero original-header">
  <video data-header-animation data-src="_pocket/header.mp4" muted loop playsinline preload="none" aria-hidden="true" hidden></video>
  <div><h1><a href="https://fuckyeah.3xink.com/">Do Not Enter</a></h1><p>(unless you like cool shit)</p><button type="button" data-header-motion hidden>Play animation</button></div>
</section>
<?php elseif (in_array($page, ['gallery','archive','cinema','text','files'], true)): ?>
<div class="page-tools"><button type="button" data-reader aria-pressed="false">Reader mode</button><button type="button" data-share>Share page</button><input data-share-link aria-label="Page link" readonly hidden></div>
<?php endif;?>
<?php if(in_array($page,['gallery','archive','cinema'],true)):
$kind=['gallery'=>'image','archive'=>'pdf','cinema'=>'video'][$page];
$query=trim(substr(inputString($_GET, 'q'), 0, 160));
$group=inputString($_GET, 'group');
$collection=array_values(array_filter($assets, fn($a) => $a['public'] && $a['kind'] === $kind));
$groups=array_unique(array_column($collection, 'gallery'));
natcasesort($groups);
$rows=array_values(array_filter($collection, fn($a) => ($group === '' || $a['gallery'] === $group)
    && ($query === '' || stripos($a['title'].' '.$a['gallery'], $query) !== false)));
$offset=max(0, min(count($rows), (int)inputString($_GET, 'start')));
$limit=24;
?>
<h1><?=h(ucfirst($page))?></h1>
<form class="collection-filter" method="get">
<input type="hidden" name="page" value="<?=h($page)?>">
<label for="search">Search this collection<input type="search" id="search" name="q" placeholder="Title or gallery" maxlength="160" value="<?=h($query)?>"></label>
<label for="group">Gallery<select id="group" name="group"><option value="">All galleries</option><?php foreach($groups as $g): ?>
<option <?=$group===$g?'selected':''?>><?=h($g)?></option><?php endforeach; ?></select></label><button>Search</button>
</form>
<p role="status"><?=count($rows) ? count($rows).' published' : 'No matching published media.'?></p>
<div class="grid"><?php foreach(array_slice($rows, $offset, $limit) as $row):
 $url='?action=media&amp;id='.rawurlencode($row['id']); ?>
<article class="media-card">
<?php if($kind==='video'): ?><video controls playsinline preload="none" src="<?=$url?>"></video>
<?php elseif($kind==='image'||$row['cover']): ?><img loading="lazy" src="<?=$kind==='image'?$url:'?action=cover&amp;id='.rawurlencode($row['id'])?>" alt="<?=h($row['title'])?>">
<?php else: ?><div class="cover">PDF</div><?php endif; ?>
<h2><?=h($row['title'])?></h2><p><?=h($row['gallery'])?></p>
<?php if($kind==='pdf'): ?><a class="action" data-pdf href="<?=$url?>" download>Download PDF</a><?php endif; ?>
</article>
<?php endforeach; ?></div>
<nav aria-label="Collection pages"><?php foreach (['Previous'=>$offset-$limit,'Next'=>$offset+$limit] as $label=>$start): if($start>=0 && $start<count($rows)): ?>
<a href="?page=<?=h($page)?>&amp;q=<?=rawurlencode($query)?>&amp;group=<?=rawurlencode($group)?>&amp;start=<?=$start?>"><?=h($label)?></a><?php endif; endforeach; ?></nav>
<?php if($kind==='pdf'): ?>
<dialog id="pdf-warning" aria-labelledby="pdf-heading"><h2 id="pdf-heading">Download this PDF?</h2><p>Unknown PDFs can contain deceptive links or attachments. Download only if you trust the source.</p><form method="dialog"><button value="accept">Understand and download</button> <button value="cancel">Cancel</button></form></dialog>
<script>
const pdfWarning = document.getElementById('pdf-warning');
let pendingPdf;
for (const link of document.querySelectorAll('[data-pdf]')) link.addEventListener('click', event => {
  if (document.cookie.split('; ').includes('pdfConsent=1')) return;
  event.preventDefault();
  pendingPdf = link.href;
  pdfWarning.returnValue = 'cancel';
  pdfWarning.showModal();
});
pdfWarning.addEventListener('close', () => {
  if (pdfWarning.returnValue !== 'accept' || !pendingPdf) return;
  document.cookie = 'pdfConsent=1; Max-Age=31536000; Path=/; SameSite=Lax' + (location.protocol === 'https:' ? '; Secure' : '');
  location.href = pendingPdf;
});
</script>
<?php endif; ?>
<?php if($page==='cinema'): foreach($legacy['home']['videos'] as $id): ?><article><a href="https://www.youtube.com/watch?v=<?=h($id)?>">Original video reference <?=h($id)?></a> <button onclick="let f=document.createElement('iframe');f.src='https://www.youtube-nocookie.com/embed/<?=h($id)?>';f.allowFullscreen=true;this.replaceWith(f)">Load external player</button></article><?php endforeach;endif; ?>
<?php elseif($page==='files'): ?>
<h1>File library</h1>
<?php if($largeFiles === null): ?><p>File delivery is currently disabled.</p><?php else:
$query=trim(substr(inputString($_GET, 'q'), 0, 160));
$rows=fileLibraryRows($largeFiles, $query);
$offset=max(0, (int)inputString($_GET, 'start')); $limit=48;
?>
<form class="collection-filter" method="get"><input type="hidden" name="page" value="files">
<label for="files-q">Find a file<input id="files-q" name="q" type="search" maxlength="160" value="<?=h($query)?>"></label>
<button>Search</button></form>
<p role="status"><?=count($rows)?> <?=count($rows) === 1 ? 'file' : 'files'?></p>
<div class="grid"><?php foreach(array_slice($rows, $offset, $limit) as $row):
 $url='?action=file&amp;name='.rawurlencode($row['name']); ?>
<article class="media-card"><h2><?=h($row['name'])?></h2><p><?=number_format($row['size'])?> bytes</p>
<?php if(str_starts_with($row['mime'], 'video/')): ?><video controls playsinline preload="none" src="<?=$url?>"></video>
<?php elseif(str_starts_with($row['mime'], 'audio/')): ?><audio controls preload="none" src="<?=$url?>"></audio><?php endif; ?>
<a class="action" download href="<?=$url?>&amp;download=1">Download</a></article>
<?php endforeach; ?></div>
<nav aria-label="File pages"><?php foreach (['Previous'=>$offset-$limit,'Next'=>$offset+$limit] as $label=>$start): if($start>=0 && $start<count($rows)): ?>
<a href="?page=files&amp;q=<?=rawurlencode($query)?>&amp;start=<?=$start?>"><?=h($label)?></a><?php endif; endforeach; ?></nav>
<?php endif; ?>
<?php elseif($page==='text'): ?><h2>Continuous text</h2><?php foreach(readRows('text') as $x)if($x['public'])echo '<article><pre>'.h($x['body']).'</pre><small>'.h($x['time']).'</small></article>';?><form method="post" action="?action=append"><?=token()?><textarea name="body" required maxlength="16000"></textarea><button>Submit contribution</button><p>Public contributions are reviewed before publication.</p></form>
<?php elseif($page==='admin'): ?><h2>Archive administration</h2><?php if(!admin()): ?><form method="post" action="?action=login"><?=token()?><input type="password" name="password" required><button>Sign in</button></form><?php else: ?><form method="post" action="?action=logout"><?=token()?><button>Sign out</button></form><form method="post" enctype="multipart/form-data" action="?action=upload"><?=token()?><input type="file" name="file" required><input name="title" placeholder="Optional title"><input name="gallery" placeholder="Gallery name"><button>Import privately</button></form><?php foreach($assets as $a): ?><article><form method="post" action="?action=publish"><?=token()?><input type="hidden" name="id" value="<?=h($a['id'])?>"><input name="title" value="<?=h($a['title'])?>"><input name="gallery" value="<?=h($a['gallery'])?>"><label><input type="checkbox" name="approved" <?=$a['public']?'checked':''?>> Approve public distribution (rights and safety reviewed)</label><button>Save</button></form><a href="?action=media&id=<?=h($a['id'])?>">Preview original</a></article><?php endforeach;foreach(readRows('text') as $x): ?><form method="post" action="?action=moderate"><?=token()?><input type="hidden" name="id" value="<?=h($x['id'])?>"><textarea name="body"><?=h($x['body'])?></textarea><label><input type="checkbox" name="approved" <?=$x['public']?'checked':''?>> Publish</label><button>Save text</button></form><?php endforeach;endif;?>
<?php elseif($page==='tools'): ?><h2>Tools</h2><textarea id="note" placeholder="Local notepad / speech"></textarea><button onclick="speechSynthesis.speak(new SpeechSynthesisUtterance(note.value))">Speak</button><button onclick="speechSynthesis.cancel()">Stop</button><button onclick="let a=document.createElement('a');a.href=URL.createObjectURL(new Blob([note.value]));a.download='note.txt';a.click()">Export note</button><script>note.value=localStorage.getItem('note')||'';note.oninput=()=>localStorage.setItem('note',note.value)</script><h3>Paint</h3><input type="color" id="color"><canvas id="paint" width="800" height="500" style="width:100%;background:white;touch-action:none"></canvas><button onclick="let a=document.createElement('a');a.href=paint.toDataURL();a.download='paint.png';a.click()">Save painting</button><script>let ctx=paint.getContext('2d'),down=false;ctx.fillStyle='white';ctx.fillRect(0,0,800,500);function point(e){let r=paint.getBoundingClientRect();return [(e.clientX-r.left)*800/r.width,(e.clientY-r.top)*500/r.height]}paint.onpointerdown=e=>{down=true;paint.setPointerCapture(e.pointerId);ctx.beginPath();ctx.moveTo(...point(e))};paint.onpointermove=e=>{if(down){ctx.lineTo(...point(e));ctx.strokeStyle=color.value;ctx.lineWidth=4;ctx.stroke()}};paint.onpointerup=paint.onpointercancel=()=>down=false</script>
<?php else: ?><h2><?=h($page)?></h2><?php if(isset($legacy[$page]))echo '<pre>'.h($legacy[$page]['text']).'</pre>';if($page==='goods')echo '<a href="https://fuckyeah.3xink.com">Existing merchandise store</a>';if($page==='home')echo '<p><a href="?page=cinema">Explore original video references</a></p>';else echo '<p>Legacy page recovered; original interactive functionality may still require restoration.</p>';?><h3>Original site directory</h3><div class="grid"><?php foreach($legacy as $p=>$x)echo '<a href="?page='.rawurlencode($p).'">'.h($p).'</a>';?></div><?php endif;?></main>
<nav class="bottomnav" aria-label="Quick navigation"><?php foreach (['home','gallery','archive','cinema',$largeFiles !== null?'files':'text'] as $p): ?>
<a href="?page=<?=$p?>" <?=$page===$p?'aria-current="page"':''?>><?=h($nav[$p])?></a><?php endforeach; ?></nav></html>
