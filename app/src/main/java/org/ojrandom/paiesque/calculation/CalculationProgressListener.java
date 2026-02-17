package org.ojrandom.paiesque.calculation;

public interface CalculationProgressListener {
    /**
     * Progress update for the UI (progress bar, status text)
     * @param currentStep Current step number
     * @param totalSteps Total number of steps
     * @param status Human-readable status message
     */
    void onProgressUpdate(int currentStep, int totalSteps, String status);

    /**
     * Called when all calculations are complete
     * @param hasHeartRateData Whether any heart rate data was found/processed
     */
    void onAllCalculationsComplete(Boolean hasHeartRateData);

    /**
     * Batch progress for large operations (like database imports)
     * @param currentBatch Current batch number
     * @param totalBatches Total number of batches
     * @param batchType Type of batch being processed
     */
    void onBatchProgress(int currentBatch, int totalBatches, String batchType);

    /**
     * Error occurred during calculations
     * @param errorMessage Error description
     */
    void onError(String errorMessage);
}