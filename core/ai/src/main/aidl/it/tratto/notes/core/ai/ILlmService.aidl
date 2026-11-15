package it.tratto.notes.core.ai;

/** Local AI in the isolated process. */
interface ILlmService {
    /** Loads the model from a read-only descriptor; false if it cannot be loaded. */
    boolean load(in ParcelFileDescriptor model, int threads);

    /** Continues [prompt] for at most [maxTokens] tokens; null on failure. */
    String complete(String prompt, int maxTokens);
}
