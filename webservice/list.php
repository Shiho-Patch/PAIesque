<?php
// list.php – return available recording dates for a device

require_once __DIR__ . '/auth.php';

header('Content-Type: application/json');
$logger = Logger::getInstance();
$logger->debug('list.php called');
requireAuth();

if ($_SERVER['REQUEST_METHOD'] !== 'GET') {
    http_response_code(405);
    $logger->warn('list.php: method not allowed (' . $_SERVER['REQUEST_METHOD'] . ')');
    echo json_encode(['error' => 'Method Not Allowed']);
    exit;
}

$userUuid   = $_GET['user_uuid']   ?? null;
$groupUuid  = $_GET['group_uuid']  ?? null;
$deviceName = $_GET['device_name'] ?? null;

if (!$userUuid || !$groupUuid || !$deviceName ||
    !preg_match('/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i', $userUuid) ||
    !preg_match('/^[a-zA-Z0-9_]+$/', $deviceName)) {
    http_response_code(400);
    $logger->warn('list.php: invalid parameters user=' . ($userUuid ?? 'null') . ' dev=' . ($deviceName ?? 'null'));
    echo json_encode(['error' => 'Invalid parameters']);
    exit;
}

$dir = DATA_DIR . '/' . $userUuid . '_' . $groupUuid;
if (!is_dir($dir)) {
    $logger->debug("list.php: directory not found $dir");
    echo json_encode(['dates' => []]);
    exit;
}

$dates = [];
$pattern = $dir . '/*_' . $deviceName . '.csv';
foreach (glob($pattern) as $file) {
    $base = basename($file);
    // extract YYYYMMDD from filename like 20260604_HRM_600.csv
    if (preg_match('/^(\d{8})_/', $base, $m)) {
        $ymd = $m[1];
        $dates[] = substr($ymd, 0, 4) . '-' . substr($ymd, 4, 2) . '-' . substr($ymd, 6, 2);
    }
}
sort($dates);

$logger->info('list.php: returning ' . count($dates) . ' dates for ' . $userUuid . '/' . $deviceName);
echo json_encode(['dates' => $dates]);