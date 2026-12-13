package com.healthplus.common.validation;

/** Field formats shared by every service (and mirrored in the Android app's validator). */
public final class Patterns {

    private Patterns() {
    }

    /** 11 digits starting with 199 or 197. */
    public static final String MOBILE = "^(199|197)\\d{8}$";

    /** Issued CID: letters and digits, up to 32 characters. */
    public static final String CID = "^[A-Za-z0-9]{1,32}$";

    /** Net ID: 3-32 letters, digits, '.', '_' or '-'. */
    public static final String NET_ID = "^[A-Za-z0-9._-]{3,32}$";

    public static final String GENDER = "MALE|FEMALE";
}
