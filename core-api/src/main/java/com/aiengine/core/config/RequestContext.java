package com.aiengine.core.config;

public final class RequestContext {

    public static final ScopedValue<String> REQUEST_ID = ScopedValue.newInstance();

    private RequestContext() {
    }

    public static String currentRequestId() {
        return REQUEST_ID.isBound() ? REQUEST_ID.get() : "unknown";
    }
}
