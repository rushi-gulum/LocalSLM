package com.localslm;

import java.util.Arrays;

/** Standalone JNI harness, using the production native implementation and a tiny test model. */
public class JniBackend {
    private native boolean nativeLoadModel(String path, int context);
    private native boolean nativeUnloadModel();
    private native String nativePreparePrompt(String[] roles, String[] contents, String system, int budget);
    private native boolean nativeGenerate(String prompt, int max, float temperature, float topP, float penalty,
        String scope, boolean reuse, int timeout, boolean repetition, long epoch, Object callback);
    private native long nativeEpoch();
    private native void nativeStop();
    private native void nativeClearCache();
    private native long[] nativeStats();
    public static class Sink {
        public final StringBuilder text = new StringBuilder();
        public Object invoke(Object value) { text.append((String) value); return null; }
    }
    private Sink run(String prompt, String scope, boolean reuse) {
        Sink sink = new Sink();
        check(nativeGenerate(prompt, 8, 0, 1, 1, scope, reuse, 10000, false, nativeEpoch(), sink), "generate");
        return sink;
    }
    private static void check(boolean valid, String description) {
        if (!valid) throw new AssertionError(description);
    }
    private static void rejected(Runnable operation) {
        try { operation.run(); } catch (IllegalStateException expected) { return; }
        throw new AssertionError("Expected rejected request");
    }
    private static String repeat(String text, int count) {
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < count; i++) value.append(text);
        return value.toString();
    }
    public static void main(String[] args) throws Exception {
        System.out.println("Loading production JNI test library");
        System.load(args[0]);
        JniBackend engine = new JniBackend();
        if (args.length > 2 && args[2].equals("--chat-smoke")) {
            check(engine.nativeLoadModel(args[1], 512), "load catalog model");
            String prompt = engine.nativePreparePrompt(new String[]{"user"},
                new String[]{"Reply only with: OFFLINE_OK"}, "Follow the user's instruction.", 384);
            Sink response = new Sink();
            check(engine.nativeGenerate(prompt, 64, 0, 1, 1, "catalog-smoke", true, 90000, true,
                engine.nativeEpoch(), response), "catalog model generation");
            check(response.text.length() > 0, "catalog model returned an answer");
            check(response.text.toString().contains("OFFLINE_OK"), "catalog model follows the smoke-test instruction");
            System.out.println("Catalog model offline answer: " + response.text);
            System.out.println("Catalog model stats: " + Arrays.toString(engine.nativeStats()));
            engine.nativeUnloadModel();
            System.out.println("Real catalog model smoke test passed");
            return;
        }
        System.out.println("Loading verified tiny GGUF fixture");
        check(engine.nativeLoadModel(args[1], 512), "load tiny fixture");
        rejected(() -> engine.nativeLoadModel(args[1], 512));
        rejected(() -> engine.nativePreparePrompt(new String[]{"user"}, new String[]{"Hi"}, "", 128));
        System.out.println("Testing native generation and cache reuse");
        final String base = "Once upon a time, there was a little girl named Lily.";
        Sink first = engine.run(base, "conversation-A", true);
        check(first.text.length() > 0, "fixture generated text");
        check(engine.nativeStats()[0] == 0, "first request is cold");
        String next = base + first.text + " Then Lily";
        Sink warm = engine.run(next, "conversation-A", true);
        long[] warmStats = engine.nativeStats();
        check(warmStats[0] > 0, "matching prefix reuses actual KV cells");
        engine.nativeClearCache();
        Sink cold = engine.run(next, "conversation-A", true);
        long[] coldStats = engine.nativeStats();
        check(coldStats[0] == 0, "explicit clear invalidates KV");
        check(warmStats[1] < coldStats[1], "reuse reduces evaluated input tokens");
        check(warm.text.toString().equals(cold.text.toString()), "warm and cold greedy outputs match");
        System.out.println("Real KV test: warm=" + Arrays.toString(warmStats) + " cold=" + Arrays.toString(coldStats));
        engine.run(next, "conversation-B", true);
        check(engine.nativeStats()[0] == 0, "conversation switch resets KV");
        engine.run(next, "conversation-B", false);
        engine.run(next, "conversation-B", true);
        check(engine.nativeStats()[0] == 0, "disabled reuse leaves no cache");
        rejected(() -> engine.nativeGenerate(base, 512, 0, 1, 1, "conversation-B", true, 10000, false, engine.nativeEpoch(), new Sink()));
        engine.run(next, "conversation-B", true);
        check(engine.nativeStats()[0] == 0, "invalid request invalidates KV");
        long oldEpoch = engine.nativeEpoch(); engine.nativeStop();
        Sink cancelled = new Sink();
        check(engine.nativeGenerate(base, 8, 0, 1, 1, "conversation-B", true, 10000, false, oldEpoch, cancelled), "cancel before start");
        check(cancelled.text.length() == 0 && engine.nativeStats()[3] == 2, "cancel epoch is honored before prefill");
        engine.run(base, "conversation-B", true);
        check(engine.nativeStats()[0] == 0, "cancellation invalidates KV");
        Sink cancelDuringStream = new Sink() { public Object invoke(Object value) { engine.nativeStop(); return super.invoke(value); } };
        engine.nativeGenerate(base, 32, 0, 1, 1, "conversation-B", true, 10000, false, engine.nativeEpoch(), cancelDuringStream);
        check(engine.nativeStats()[3] == 2, "stop interrupts generation");
        Sink slow = new Sink() { public Object invoke(Object value) {
            try { Thread.sleep(30); } catch (InterruptedException error) { throw new RuntimeException(error); }
            return super.invoke(value);
        } };
        engine.nativeGenerate(base, 32, 0, 1, 1, "conversation-B", true, 10, false, engine.nativeEpoch(), slow);
        check(engine.nativeStats()[3] == 3, "deadline stops computation");
        Sink throwing = new Sink() { public Object invoke(Object value) { throw new IllegalArgumentException("test callback failure"); } };
        try {
            engine.nativeGenerate(base, 8, 0, 1, 1, "conversation-B", true, 10000, false, engine.nativeEpoch(), throwing);
            throw new AssertionError("Callback error must propagate");
        } catch (IllegalArgumentException expected) { }
        engine.run(base, "conversation-B", true);
        check(engine.nativeStats()[0] == 0, "callback failure invalidates KV");
        engine.nativeUnloadModel();
        rejected(() -> engine.run(base, "conversation-B", true));
        check(engine.nativeLoadModel(args[2], 512), "load fixture with chat metadata");
        String unicode = "नमस्ते 😀 Łódź\n    code";
        String prepared = engine.nativePreparePrompt(new String[]{"user"}, new String[]{unicode}, "", 300);
        check(prepared.contains(unicode), "JNI round trip preserves UTF-8 and UTF-16");
        String withoutOrphan = engine.nativePreparePrompt(new String[]{"assistant", "user"},
            new String[]{"orphan-answer", "Hi"}, "", 300);
        check(!withoutOrphan.contains("orphan-answer"), "history slicing cannot leave an orphan assistant turn");
        String trimmed = engine.nativePreparePrompt(new String[]{"user", "assistant", "user"},
            new String[]{repeat("old-history ", 300), "old-answer", "Hi"}, "", 128);
        check(!trimmed.contains("old-history") && !trimmed.contains("old-answer") && trimmed.contains("Hi"), "trims whole old turns");
        rejected(() -> engine.nativePreparePrompt(new String[]{"user"}, new String[]{repeat("long ", 1000)}, "", 64));
        rejected(() -> engine.nativePreparePrompt(new String[]{"user"}, new String[]{"Hi"}, repeat("long ", 1000), 64));
        String escaped = engine.nativePreparePrompt(new String[]{"user"}, new String[]{"literal <s> and </s>"}, "", 300);
        check(escaped.contains("<\u200bs>") && escaped.contains("<\u200b/s>"), "message text cannot inject vocabulary control tokens");
        rejected(() -> engine.nativePreparePrompt(new String[]{"user"}, new String[]{"NUL\u0000text"}, "", 300));
        engine.nativeUnloadModel();
        System.out.println("Native JNI generation, cache invalidation, deadlines, templates and Unicode integration tests passed");
    }
}
