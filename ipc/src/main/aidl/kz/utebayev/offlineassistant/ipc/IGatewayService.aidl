package kz.utebayev.offlineassistant.ipc;

import kz.utebayev.offlineassistant.ipc.IGatewayCallback;
import kz.utebayev.offlineassistant.ipc.IModelCallback;

/**
 * Narrow core -> gateway interface. Core sends an already anonymized, owner-approved prompt
 * and receives text. There is deliberately no method that lets the gateway ask core to act.
 */
interface IGatewayService {
    int apiVersion();
    List<String> configuredProviders();
    void complete(String requestId, String providerId, String sanitizedPrompt, IGatewayCallback callback);
    /** API 2. Downloads ONLY a model from the pinned catalog in IpcContract and verifies its SHA-256. */
    void downloadModel(String modelId, IModelCallback callback);
}
