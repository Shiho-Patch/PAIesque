<?php
// config.php – all server‑side configuration

define('DATA_DIR', __DIR__ . '/data');        // must be writable
define('LOGS_DIR', __DIR__ . '/logs');        // must be writable
define('MAX_FILE_AGE_DAYS', 30);              // how long to keep files
define('LOG_LEVEL', 'DEBUG');                  // DEBUG, INFO, WARN, ERROR
define('LOG_MAX_SIZE_MB', 10);                // max log file size before roll
define('LOG_MAX_FILES', 5);                   // number of rotated logs

// Allowed API keys (store SHA‑256 hashes of the real keys)
$VALID_API_KEYS = [
    'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855',
    '84983c60f7daadc1cb8698621f802c0d9f9a3c3c295c810748fb048115c186ec',
];

// Allowed User‑Agent strings
$VALID_USER_AGENTS = [
    'Paiesque/77',
    'Paiesque/77-DEBUG',
];