package com.healthplus.common.web;

/**
 * Headers set by the gateway after it validates the JWT. Downstream services trust them
 * only because the App Service access restrictions (infra/bicep/main.bicep) let only apps in the
 * services' VNet subnet call them, which makes the gateway their sole ingress.
 */
public final class Headers {
    public static final String USER_ID = "X-User-Id";
    public static final String USER_ROLES = "X-User-Roles";
    public static final String LOCALE = "Accept-Language";

    private Headers() {
    }
}
