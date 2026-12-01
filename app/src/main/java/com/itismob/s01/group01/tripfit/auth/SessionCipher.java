package com.itismob.s01.group01.tripfit.auth;

/** Authenticated encryption seam for the stored session. */
public interface SessionCipher {

    /** @throws SessionCipherException if the data cannot be encrypted */
    byte[] encrypt(byte[] plain);

    /** @throws SessionCipherException if the data is corrupt, tampered with, or the key is gone */
    byte[] decrypt(byte[] data);
}
