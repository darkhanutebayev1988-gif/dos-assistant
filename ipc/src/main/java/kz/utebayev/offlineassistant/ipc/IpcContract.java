package kz.utebayev.offlineassistant.ipc;

public final class IpcContract {
    public static final String ACTION_BIND = "kz.utebayev.offlineassistant.gateway.BIND";
    public static final String GATEWAY_PACKAGE = "kz.utebayev.offlineassistant.gateway";
    public static final String CORE_PACKAGE = "kz.utebayev.offlineassistant.core";
    public static final String PERMISSION = "kz.utebayev.offlineassistant.permission.USE_GATEWAY";
    public static final int API_VERSION = 4;
    public static final int MAX_PROMPT_CHARS = 8000;
    public static final int MAX_REPLY_CHARS = 8000;
    public static final String[] PROVIDERS = {"openai", "gemini", "anthropic", "xai", "deepseek"};

    /** Read-only provider in the gateway that serves verified model zips; protected by PERMISSION. */
    public static final String MODELS_AUTHORITY = "kz.utebayev.offlineassistant.gateway.models";

    /**
     * Pinned Vosk model catalog (Apache 2.0, alphacephei.com). The gateway downloads only these URLs and
     * both apps check the SHA-256 below, so a swapped or corrupted file is rejected on both sides.
     * Hashes were computed from the official files on 2026-12-13.
     */
    public static final String[] MODEL_IDS = {"kk", "ru", "en"};
    public static final String[] MODEL_NAMES = {"vosk-model-small-kz-0.42", "vosk-model-small-ru-0.22", "vosk-model-small-en-us-0.15"};
    public static final String[] MODEL_SHA256 = {
        "b6d6bfe6195c866805bd18b1f56723e4d2ba4866e81df1481006d0c5704fda4f",
        "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4",
        "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498",
    };
    public static final long[] MODEL_BYTES = {59697294L, 46236750L, 41205931L};
    public static final String MODEL_URL_PREFIX = "https://alphacephei.com/vosk/models/";

    /**
     * Pinned offline LLM for free-form commands (stage 3). Qwen3-1.7B, Apache 2.0, GGUF Q4_K_M by unsloth,
     * pinned to an exact Hugging Face commit. The gateway downloads only this URL; both apps check the SHA-256.
     * Requires API_VERSION >= 3 in the gateway.
     */
    public static final String LLM_ID = "llm";
    public static final String LLM_FILE = "Qwen3-1.7B-Q4_K_M.gguf";
    public static final String LLM_URL =
        "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/d7f544eead698dbd1f15126ef60b45a1e1933222/Qwen3-1.7B-Q4_K_M.gguf";
    public static final String LLM_SHA256 = "b139949c5bd74937ad8ed8c8cf3d9ffb1e99c866c823204dc42c0d91fa181897";
    public static final long LLM_BYTES = 1107409472L;

    /**
     * v16 offline Whisper (whisper.cpp ggml). Kazakh fine-tuned Whisper-base (akuzdeuov/whisper-base.kk, Apache-2.0, trained on
     * ISSAI KSC2), converted to ggml q8_0 by Evisaai; pinned to an exact Hugging Face commit. Kazakh only.
     * Requires API_VERSION >= 4 in the gateway. Hash computed from the downloaded file on 2026-12-13 (matches the model card).
     */
    public static final String WHISPER_ID = "whisper";
    public static final String WHISPER_FILE = "ggml-whisper-base-kk-q8_0.bin";
    public static final String WHISPER_URL =
        "https://huggingface.co/Evisaai/qazai-whisper-base-kk/resolve/2280f9115438b9d01394e939a8b18bfddd11bf71/ggml-whisper-base-kk-q8_0.bin";
    public static final String WHISPER_SHA256 = "a7feb18fe92096a2bfde6c4d49c0a3d4dea4777bc8dde9be88c4e2103a880191";
    public static final long WHISPER_BYTES = 81768602L;
    /** Languages the pinned Whisper model was trained for; other languages stay on Vosk. */
    public static final String[] WHISPER_LANGS = {"kk"};

    /** True for every downloadable id (Vosk models, the LLM and Whisper). */
    public static boolean isKnownModel(String id) { return LLM_ID.equals(id) || WHISPER_ID.equals(id) || modelIndex(id) >= 0; }
    public static String urlFor(String id) {
        if (LLM_ID.equals(id)) return LLM_URL;
        if (WHISPER_ID.equals(id)) return WHISPER_URL;
        int i = modelIndex(id); return i < 0 ? null : MODEL_URL_PREFIX + MODEL_NAMES[i] + ".zip";
    }
    public static String shaFor(String id) {
        if (LLM_ID.equals(id)) return LLM_SHA256;
        if (WHISPER_ID.equals(id)) return WHISPER_SHA256;
        int i = modelIndex(id); return i < 0 ? null : MODEL_SHA256[i];
    }
    public static long bytesFor(String id) {
        if (LLM_ID.equals(id)) return LLM_BYTES;
        if (WHISPER_ID.equals(id)) return WHISPER_BYTES;
        int i = modelIndex(id); return i < 0 ? -1L : MODEL_BYTES[i];
    }
    public static String fileNameFor(String id) {
        if (LLM_ID.equals(id)) return LLM_FILE;
        if (WHISPER_ID.equals(id)) return WHISPER_FILE;
        return id + ".zip";
    }

    public static int modelIndex(String id) {
        if (id == null) return -1;
        for (int i = 0; i < MODEL_IDS.length; i++) if (MODEL_IDS[i].equals(id)) return i;
        return -1;
    }

    private IpcContract() {}
}
