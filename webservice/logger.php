<?php
// logger.php – simple rolling file logger

class Logger {
    private static $instance = null;
    private $logFile;
    private $currentLevel;
    private static $levels = ['DEBUG'=>0, 'INFO'=>1, 'WARN'=>2, 'ERROR'=>3];

    private function __construct() {
        $this->logFile = LOGS_DIR . '/app.log';
        $this->currentLevel = defined('LOG_LEVEL') ? strtoupper(LOG_LEVEL) : 'INFO';
        if (!isset(self::$levels[$this->currentLevel])) $this->currentLevel = 'INFO';
    }

    public static function getInstance() {
        if (self::$instance === null) {
            self::$instance = new Logger();
        }
        return self::$instance;
    }

    public function setLevel($level) {
        if (isset(self::$levels[$level])) $this->currentLevel = $level;
    }

    public function debug($msg) { $this->log('DEBUG', $msg); }
    public function info($msg)  { $this->log('INFO', $msg); }
    public function warn($msg)  { $this->log('WARN', $msg); }
    public function error($msg) { $this->log('ERROR', $msg); }

    private function log($level, $msg) {
        if (self::$levels[$level] < self::$levels[$this->currentLevel]) return;

        if (!is_dir(LOGS_DIR)) mkdir(LOGS_DIR, 0755, true);

        $line = date('Y-m-d H:i:s') . " [$level] $msg" . PHP_EOL;
        file_put_contents($this->logFile, $line, FILE_APPEND | LOCK_EX);

        if (filesize($this->logFile) > LOG_MAX_SIZE_MB * 1024 * 1024) {
            $this->rotate();
        }
    }

    private function rotate() {
        for ($i = LOG_MAX_FILES - 1; $i > 0; $i--) {
            $old = LOGS_DIR . "/app_$i.log";
            $new = LOGS_DIR . "/app_" . ($i + 1) . ".log";
            if (file_exists($old)) rename($old, $new);
        }
        if (file_exists(LOGS_DIR . '/app.log')) {
            rename(LOGS_DIR . '/app.log', LOGS_DIR . '/app_1.log');
        }
    }
}