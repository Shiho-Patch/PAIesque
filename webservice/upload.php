<?php
// upload.php – receive a recording CSV file

require_once __DIR__ . '/auth.php';

header('Content-Type: application/json');
$logger = Logger::getInstance();
$logger->debug('upload.php called');
requireAuth();

if ($_SERVER['REQUEST_METHOD'] !== 'POST') {
    http_response_code(405);
    $logger->warn('upload.php: method not allowed (' . $_SERVER['REQUEST_METHOD'] . ')');
    echo json_encode(['error' => 'Method Not Allowed']);
    exit;
}

// --- Query parameters ---
$userUuid   = $_GET['user_uuid']   ?? null;
$groupUuid  = $_GET['group_uuid']  ?? null;
$deviceName = $_GET['device_name'] ?? null;
$date       = $_GET['date']        ?? null;   // YYYYMMDD

if (!$userUuid || !$groupUuid || !$deviceName || !$date ||
    !preg_match('/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i', $userUuid) ||
    !preg_match('/^[a-zA-Z0-9_]+$/', $deviceName) ||
    !preg_match('/^\d{8}$/', $date)) {
    http_response_code(400);
    $logger->warn('upload.php: invalid parameters user=' . ($userUuid ?? 'null') . ' group=' . ($groupUuid ?? 'null') . ' dev=' . ($deviceName ?? 'null') . ' date=' . ($date ?? 'null'));
    echo json_encode(['error' => 'Invalid parameters']);
    exit;
}

// --- Read body (CSV) and normalise line endings ---
$body = file_get_contents('php://input');
if (empty($body)) {
    http_response_code(400);
    $logger->warn("upload.php: empty body from $userUuid / $groupUuid");
    echo json_encode(['error' => 'Empty body']);
    exit;
}

// Normalise all line endings to \n
$body = str_replace("\r\n", "\n", $body);
$body = str_replace("\r", "\n", $body);

$logger->debug("upload.php: received " . strlen($body) . " bytes for $userUuid / $groupUuid / $deviceName / $date");

// --- Prepare directory ---
$dir = DATA_DIR . '/' . $userUuid . '_' . $groupUuid;
if (!is_dir($dir)) {
    if (!mkdir($dir, 0755, true)) {
        http_response_code(500);
        $logger->error("upload.php: cannot create directory $dir");
        echo json_encode(['error' => 'Server error']);
        exit;
    }
    $logger->debug("upload.php: created directory $dir");
}

$filename = $date . '_' . $deviceName . '.csv';
$filepath = $dir . '/' . $filename;

// --- Validate header (first line) ---
$newHeader = strtok($body, "\n");
if ($newHeader === false) {
    http_response_code(400);
    $logger->warn("upload.php: no header from $userUuid / $groupUuid");
    echo json_encode(['error' => 'No header']);
    exit;
}
$newHeader = rtrim($newHeader);

$required = ['timestamp','heart_rate','latitude','longitude','altitude_m',
             'speed_kmh','distance_km','rmssd_1min_ms','rr_interval_ms','user_uuid'];
$newCols = explode(',', $newHeader);
foreach ($required as $req) {
    if (!in_array($req, $newCols)) {
        http_response_code(400);
        $logger->warn("upload.php: missing column $req from $userUuid / $groupUuid / $deviceName");
        echo json_encode(['error' => "Missing column: $req"]);
        exit;
    }
}

// --- Append (or create) with lock ---
$fp = fopen($filepath, 'c+');
if (!$fp) {
    http_response_code(500);
    $logger->error("upload.php: cannot open $filepath");
    echo json_encode(['error' => 'Server error']);
    exit;
}
if (flock($fp, LOCK_EX)) {
    $isNew = (fstat($fp)['size'] == 0);
    fseek($fp, 0, SEEK_END);
    if ($isNew) {
        fwrite($fp, $newHeader . PHP_EOL);
        $logger->debug("upload.php: created new file $filepath");
    }
    $bodyWithoutHeader = substr($body, strlen($newHeader) + 1);
    if (!empty(trim($bodyWithoutHeader))) {
        $written = fwrite($fp, $bodyWithoutHeader);
        if (substr($bodyWithoutHeader, -1) !== "\n") fwrite($fp, PHP_EOL);
        $logger->debug("upload.php: appended $written bytes to $filepath");
    }
    fflush($fp);
    flock($fp, LOCK_UN);
} else {
    fclose($fp);
    http_response_code(500);
    $logger->error("upload.php: lock error on $filepath");
    echo json_encode(['error' => 'Lock error']);
    exit;
}
fclose($fp);

$logger->info("upload.php: recording saved for $userUuid / $groupUuid / $deviceName / $date");
http_response_code(200);
echo json_encode(['status' => 'ok']);