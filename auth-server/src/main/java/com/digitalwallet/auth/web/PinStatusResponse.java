package com.digitalwallet.auth.web;

/** Whether the authenticated user has set a transaction PIN (drives the "create PIN" prompt). */
public record PinStatusResponse(boolean pinSet) {
}
