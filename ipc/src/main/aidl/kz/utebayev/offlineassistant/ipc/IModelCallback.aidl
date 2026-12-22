package kz.utebayev.offlineassistant.ipc;

/** Gateway -> core progress for a speech-model download. Carries no executable content. */
oneway interface IModelCallback {
    void onProgress(String modelId, long doneBytes, long totalBytes);
    /** The verified zip can now be read from content://<MODELS_AUTHORITY>/<modelId>. */
    void onReady(String modelId, String sha256);
    void onError(String modelId, String message);
}
