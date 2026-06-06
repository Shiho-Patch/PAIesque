<?php
// group.php – list members of a group with their available recording devices

require_once __DIR__ . '/auth.php';

header('Content-Type: application/json');
$logger = Logger::getInstance();
$logger->debug('group.php called');
requireAuth();

if ($_SERVER['REQUEST_METHOD'] !== 'GET') {
    http_response_code(405);
    $logger->warn('group.php: method not allowed (' . $_SERVER['REQUEST_METHOD'] . ')');
    echo json_encode(['error' => 'Method Not Allowed']);
    exit;
}

$groupUuid = $_GET['group_uuid'] ?? null;
if (!$groupUuid ||
    !preg_match('/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i', $groupUuid)) {
    http_response_code(400);
    $logger->warn('group.php: invalid group_uuid ' . ($groupUuid ?? 'null'));
    echo json_encode(['error' => 'Invalid group_uuid']);
    exit;
}

$members = [];
$pattern = DATA_DIR . '/*_' . $groupUuid;
foreach (glob($pattern) as $dir) {
    if (!is_dir($dir)) continue;

    $dirName = basename($dir);
    $userUuid = substr($dirName, 0, 36);

    // --- Collect device names from recording files ---
    $devices = [];
    foreach (glob($dir . '/*_*.csv') as $file) {
        $base = basename($file);
        // Filename: YYYYMMDD_DeviceName.csv
        if (preg_match('/^\d{8}_(.+)\.csv$/', $base, $m)) {
            $deviceName = $m[1];
            if (!in_array($deviceName, $devices)) {
                $devices[] = $deviceName;
            }
        }
    }
    sort($devices);

    // --- Read status.json for user_name and last_sample_time ---
    $statusFile = $dir . '/status.json';
    $userName = '';
    $lastSample = '';
    if (file_exists($statusFile)) {
        $statusJson = file_get_contents($statusFile);
        if ($statusJson !== false) {
            $status = json_decode($statusJson, true);
            if ($status !== null) {
                $userName = $status['user_name'] ?? '';
                $lastSample = $status['last_sample_time'] ?? '';
            }
        }
    }

    $members[] = [
        'user_uuid'        => $userUuid,
        'user_name'        => $userName,
        'last_sample_time' => $lastSample,
        'devices'          => $devices,
    ];

    $logger->debug("group.php: member $userUuid devices: " . implode(',', $devices));
}

$logger->info("group.php: returning " . count($members) . " members for group $groupUuid");
echo json_encode(['members' => $members]);