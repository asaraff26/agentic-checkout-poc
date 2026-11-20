package io.github.asaraff26.checkout.decisions;

import java.util.Map;

/**
 * Jev (TypeSafe) decision client. Placeholder: not implemented yet.
 *
 * <p>Plan: call the same endpoint the Python SDK's {@code client.system_one(model, state, questions)}
 * uses (see jev_sample_sdk.py in the project docs), either through a Java SDK if TypeSafe ships one
 * or with {@code java.net.http.HttpClient} plus a JSON library. Map Noul / Choice / Score answers
 * to {@link Answer}, and read token counts from the response's usage block. Set a short request
 * timeout: step 2 is on the critical path.
 */
public final class JevDecisionClient implements DecisionClient {

    @Override
    public String name() {
        return "jev";
    }

    @Override
    public DecisionResult ask(String state, Map<String, Question> questions, Map<String, Object> facts) {
        throw new UnsupportedOperationException("Jev client is not implemented yet. See JevDecisionClient.");
    }
}
