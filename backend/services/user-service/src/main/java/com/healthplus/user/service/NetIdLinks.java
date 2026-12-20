package com.healthplus.user.service;

/**
 * Other services that store a user's Net ID: auth-service signs app users in with it, and shops-service links shop
 * staff records to the account whose Net ID is the staff username. Changing a Net ID must change those too.
 */
public interface NetIdLinks {

    /**
     * Renames {@code from} to {@code to} for {@code userId} everywhere else, all or nothing: when a later step fails
     * the earlier ones are put back. Throws {@link com.healthplus.common.error.ApiException} 409 NET_ID_TAKEN when
     * another account or staff record uses {@code to}, 503 when a service cannot be reached.
     */
    void rename(long userId, String from, String to);
}
