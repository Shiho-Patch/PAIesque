<?php
// auth.php – centralised authentication

require_once __DIR__ . '/config.php';
require_once __DIR__ . '/logger.php';

function requireAuth() {
    $logger = Logger::getInstance();

    // --- API Key check ---
    if (!isset($_SERVER['HTTP_X_API_KEY'])) {
        http_response_code(401);
        $logger->warn('Missing API key from ' . ($_SERVER['REMOTE_ADDR'] ?? 'unknown'));
        header('Content-Type: application/json');
        echo json_encode(['error' => 'Missing API key']);
        exit;
    }
    $rawKey = $_SERVER['HTTP_X_API_KEY'];
    $hashedKey = hash('sha256', $rawKey);

    global $VALID_API_KEYS;
    if (!in_array($hashedKey, $VALID_API_KEYS)) {
        http_response_code(403);
        $logger->warn('Invalid API key: ' . substr($hashedKey, 0, 8) . '... from ' . ($_SERVER['REMOTE_ADDR'] ?? 'unknown'));
        header('Content-Type: application/json');
        echo json_encode(['error' => 'Invalid API key']);
        exit;
    }

    // --- User‑Agent check ---
    $ua = $_SERVER['HTTP_USER_AGENT'] ?? '(missing)';
    if (!in_array($ua, $GLOBALS['VALID_USER_AGENTS'])) {
        http_response_code(403);
        $logger->warn('Invalid User-Agent: ' . $ua . ' from ' . ($_SERVER['REMOTE_ADDR'] ?? 'unknown'));
        header('Content-Type: application/json');
        echo json_encode(['error' => 'Invalid User-Agent']);
        exit;
    }

    $logger->debug('Authentication OK (agent: ' . $ua . ')');
}