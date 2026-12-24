package com.company.alop.integration.infrastructure.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Resolves external secret references (e.g. {@code env://...}, {@code vault://...}) to runtime secret values.
 * Defaults fail-closed (returns {@code null}) when a reference is unconfigured so webhook verification returns 503.
 */
public class ProviderSecretResolver implements Function<String, String> {

    private final Function<String, String> envLookup;
    private final Map<String, String> runtimeOverrides = new ConcurrentHashMap<>();

    public ProviderSecretResolver() {
        this(System::getenv);
    }

    public ProviderSecretResolver(Function<String, String> envLookup) {
        this.envLookup = envLookup != null ? envLookup : k -> null;
    }

    public void registerRuntimeBinding(String secretReference, String secretValue) {
        if (secretReference != null && !secretReference.isBlank() && secretValue != null && !secretValue.isBlank()) {
            runtimeOverrides.put(secretReference.trim(), secretValue);
        }
    }

    @Override
    public String apply(String secretReference) {
        if (secretReference == null || secretReference.isBlank()) {
            return null;
        }
        String ref = secretReference.trim();
        String bound = runtimeOverrides.get(ref);
        if (bound != null && !bound.isBlank()) {
            return bound;
        }
        if (ref.startsWith("env://")) {
            String key = ref.substring("env://".length());
            String value = envLookup.apply(key);
            return (value != null && !value.isBlank()) ? value : null;
        }
        return null;
    }
}
