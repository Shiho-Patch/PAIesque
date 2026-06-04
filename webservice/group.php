<?php
// group.php – list members of a group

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
$dirs = glob($pattern);
$logger->debug("group.php: found " . count($dirs) . " directories matching $pattern");

foreach ($dirs as $dir) {
    if (!is_dir($dir)) continue;
    $statusFile = $dir . '/status.json';
    if (!file_exists($statusFile)) {
        $logger->debug("group.php: skipping $dir (no status.json)");
        continue;
    }

    $dirName = basename($dir);
    $userUuid = substr($dirName, 0, 36);

    $statusJson = file_get_contents($statusFile);
    if ($statusJson === false) {
        $logger->warn("group.php: cannot read $statusFile for user $userUuid");
        continue;
    }
    $status = json_decode($statusJson, true);
    if ($status === null) {
        $logger->warn("group.php: invalid JSON in $statusFile for user $userUuid");
        continue;
    }

    $lastSample = $status['last_sample_time'] ?? 'unknown';
    $logger->debug("group.php: member $userUuid last sample $lastSample");

    $members[] = [
        'user_uuid'        => $userUuid,
        'user_name'        => $status['user_name'] ?? '',
        'last_sample_time' => $lastSample,
        'devices'          => $status['devices'] ?? [],
    ];
}

$logger->info("group.php: returning " . count($members) . " members for group $groupUuid");
echo json_encode(['members' => $members]);