package kz.utebayev.offlineassistant.ipc;

/** Gateway -> core. Only plain text comes back; core treats it as untrusted DATA. */
oneway interface IGatewayCallback {
    void onResult(String requestId, String text);
    void onError(String requestId, String message);
}
