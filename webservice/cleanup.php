<?php
// cleanup.php – delete old files and empty directories

require_once __DIR__ . '/config.php';
require_once __DIR__ . '/logger.php';

function runCleanup() {
    $logger = Logger::getInstance();
    // $logger->setLevel('DEBUG');
    $logger->info('cleanup: started');

    $cutoff = time() - MAX_FILE_AGE_DAYS * 86400;

    if (!is_dir(DATA_DIR)) {
        $logger->debug('cleanup: DATA_DIR does not exist');
        return;
    }

    $deletedFiles = 0;
    $dirIterator = new RecursiveIteratorIterator(
        new RecursiveDirectoryIterator(DATA_DIR, RecursiveDirectoryIterator::SKIP_DOTS),
        RecursiveIteratorIterator::CHILD_FIRST
    );

    foreach ($dirIterator as $fileInfo) {
        if ($fileInfo->isDir()) continue;
        if ($fileInfo->getMTime() < $cutoff) {
            unlink($fileInfo->getRealPath());
            $logger->debug('cleanup: deleted old file ' . $fileInfo->getFilename());
            $deletedFiles++;
        }
    }

    $removedDirs = 0;
    foreach (glob(DATA_DIR . '/*', GLOB_ONLYDIR) as $dir) {
        if (count(scandir($dir)) === 2) { // . and ..
            rmdir($dir);
            $logger->debug('cleanup: removed empty directory ' . basename($dir));
            $removedDirs++;
        }
    }

    $logger->info("cleanup: finished – $deletedFiles files deleted, $removedDirs empty directories removed");
}