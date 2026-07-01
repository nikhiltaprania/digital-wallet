package com.digitalwallet.psp.domain;

/**
 * How the Mock PSP should behave for incoming charge requests.
 * <ul>
 *   <li>{@code NORMAL}   — authorize immediately.</li>
 *   <li>{@code DECLINE}  — respond 200 with status DECLINED (a business decline).</li>
 *   <li>{@code LATENCY}  — delay {@code latencyMs} then authorize (slow but OK).</li>
 *   <li>{@code TIMEOUT}  — delay {@code latencyMs} (set it beyond the caller's timeout).</li>
 *   <li>{@code ERROR_500}— respond 500 (transient provider error).</li>
 * </ul>
 */
public enum FaultMode {
    NORMAL,
    DECLINE,
    LATENCY,
    TIMEOUT,
    ERROR_500
}
