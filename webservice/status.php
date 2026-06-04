<?php
// status.php – receive current status from a user

require_once __DIR__ . '/auth.php';
require_once __DIR__ . '/cleanup.php';

header('Content-Type: application/json');
$logger = Logger::getInstance();
$logger->debug('status.php called');
requireAuth();

// --- Only POST ---
if ($_SERVER['REQUEST_METHOD'] !== 'POST') {
    http_response_code(405);
    $logger->warn('status.php: method not allowed (' . $_SERVER['REQUEST_METHOD'] . ')');
    echo json_encode(['error' => 'Method Not Allowed']);
    exit;
}

// --- Read JSON body ---
$input = file_get_contents('php://input');
$data = json_decode($input, true);
if ($data === null) {
    http_response_code(400);
    $logger->warn('status.php: invalid JSON');
    echo json_encode(['error' => 'Invalid JSON']);
    exit;
}

$logger->debug('status.php: received ' . strlen($input) . ' bytes');

// --- Validate required fields ---
$userUuid = $data['user_uuid'] ?? null;
$groupUuid = $data['group_uuid'] ?? null;
if (!$userUuid || !$groupUuid ||
    !preg_match('/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i', $userUuid)) {
    http_response_code(400);
    $logger->warn('status.php: invalid UUID user=' . ($userUuid ?? 'null') . ' group=' . ($groupUuid ?? 'null'));
    echo json_encode(['error' => 'Invalid UUID']);
    exit;
}

// --- Prepare directory ---
$dir = DATA_DIR . '/' . $userUuid . '_' . $groupUuid;
if (!is_dir($dir)) {
    if (!mkdir($dir, 0755, true)) {
        http_response_code(500);
        $logger->error("status.php: cannot create directory $dir");
        echo json_encode(['error' => 'Server error']);
        exit;
    }
    $logger->debug("status.php: created directory $dir");
}

// --- Build status file content ---
$status = [
    'user_uuid'        => $userUuid,
    'group_uuid'       => $groupUuid,
    'user_name'        => $data['user_name'] ?? '',
    'group_name'       => $data['group_name'] ?? '',
    'last_sample_time' => $data['last_sample_time'] ?? '',
    'heart_rate'       => $data['heart_rate'] ?? null,
    'hrv'              => $data['hrv'] ?? null,
    'location'         => $data['location'] ?? null,
    'speed'            => $data['speed'] ?? null,
    'altitude'         => $data['altitude'] ?? null,
    'distance'         => $data['distance'] ?? null,
    'devices'          => $data['devices'] ?? [],
];

// Content validation
if ($status['heart_rate'] !== null &&
    (!is_int($status['heart_rate']) || $status['heart_rate'] < 20 || $status['heart_rate'] > 250)) {
    http_response_code(400);
    $logger->warn('status.php: invalid heart_rate=' . $status['heart_rate'] . ' from user ' . $userUuid);
    echo json_encode(['error' => 'Invalid heart_rate']);
    exit;
}

$logger->debug('status.php: writing status for user=' . $userUuid . ' group=' . $groupUuid);

// --- Atomic write ---
$temp  = $dir . '/status.tmp';
$final = $dir . '/status.json';
if (file_put_contents($temp, json_encode($status, JSON_UNESCAPED_SLASHES)) === false) {
    http_response_code(500);
    $logger->error("status.php: cannot write $temp");
    echo json_encode(['error' => 'Server error']);
    exit;
}
if (!rename($temp, $final)) {
    @unlink($temp);
    http_response_code(500);
    $logger->error("status.php: cannot rename $temp to $final");
    echo json_encode(['error' => 'Server error']);
    exit;
}

$logger->info("status.php: status updated for $userUuid/$groupUuid");

// --- Daily cleanup trigger ---
$lock = DATA_DIR . '/cleanup_' . date('Ymd') . '.lock';
if (!file_exists($lock)) {
    $logger->debug('status.php: triggering daily cleanup');
    @touch($lock);
    runCleanup();
}

http_response_code(200);
echo json_encode(['status' => 'ok']);