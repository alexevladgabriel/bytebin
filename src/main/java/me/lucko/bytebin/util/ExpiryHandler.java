/*
 * This file is part of bytebin, licensed under the MIT License.
 *
 *  Copyright (c) lucko (Luck) <luck@lucko.me>
 *  Copyright (c) contributors
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy
 *  of this software and associated documentation files (the "Software"), to deal
 *  in the Software without restriction, including without limitation the rights
 *  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *  copies of the Software, and to permit persons to whom the Software is
 *  furnished to do so, subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *  SOFTWARE.
 */

package me.lucko.bytebin.util;

import com.google.common.base.Functions;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;

public final class ExpiryHandler {

    /** upper bound for a requested lifetime (100 years), to keep date maths sane */
    private static final long MAX_REQUESTED_MINUTES = Duration.ofDays(36_500).toMinutes();

    private final Duration defaultLifetime;
    private final Map<String, Duration> specificLifetimes;
    /** keys that may pick any lifetime, including "never" */
    private final List<byte[]> unlimitedKeys;

    /**
     * Creates a new expiry handler.
     *
     * @param lifetime the number of minutes before content should expire
     * @param lifetimeSpecific the number of minutes before content from certain sources should expire
     */
    public ExpiryHandler(long lifetime, Map<String, Long> lifetimeSpecific) {
        this(lifetime, lifetimeSpecific, List.of());
    }

    /**
     * Creates a new expiry handler.
     *
     * @param lifetime the number of minutes before content should expire
     * @param lifetimeSpecific the number of minutes before content from certain sources should expire
     * @param unlimitedKeys keys that may request any lifetime, including none
     */
    public ExpiryHandler(long lifetime, Map<String, Long> lifetimeSpecific, Collection<String> unlimitedKeys) {
        this.unlimitedKeys = unlimitedKeys.stream()
                .filter(key -> !key.isBlank())
                .map(key -> key.getBytes(StandardCharsets.UTF_8))
                .collect(ImmutableList.toImmutableList());
        this.defaultLifetime = toDuration(lifetime);
        this.specificLifetimes = lifetimeSpecific.entrySet().stream().collect(ImmutableMap.toImmutableMap(
                Map.Entry::getKey,
                Functions.compose(ExpiryHandler::toDuration, Map.Entry::getValue))
        );
    }

    /**
     * Gets if content ever expires.
     *
     * @return if this expiry handler has any expiry times configured
     */
    public boolean hasExpiryTimes() {
        return !this.defaultLifetime.isZero() || !this.specificLifetimes.isEmpty();
    }

    /**
     * Gets the expiry time to use for a piece of submitted content with the given parameters.
     *
     * @param userAgent the user agent of the client that posted the content
     * @param origin the origin of the client that posted the content
     * @param host the host that was used when posting the content
     * @return the expiry time, or {@link Instant#MAX} if it should never expire
     */
    public Date getExpiry(String userAgent, String origin, String host) {
        Duration duration = this.specificLifetimes.getOrDefault(userAgent,
                this.specificLifetimes.getOrDefault(origin,
                        this.specificLifetimes.getOrDefault(host,
                                this.defaultLifetime
                        )
                )
        );
        if (duration.isZero()) {
            return null;
        }

        return new Date(Instant.now().plus(duration).toEpochMilli());
    }

    /**
     * Gets the expiry time for content whose client asked for a specific lifetime
     * (see {@link #parseRequestedLifetime(String)}).
     *
     * <p>A request can only shorten the lifetime: it is capped at the one that
     * would otherwise apply.</p>
     *
     * @param userAgent the user agent of the client that posted the content
     * @param origin the origin of the client that posted the content
     * @param host the host that was used when posting the content
     * @param requested the requested lifetime, or null for the default
     * @return the expiry time, or null if it should never expire
     */
    public Date getExpiry(String userAgent, String origin, String host, Duration requested) {
        return getExpiry(userAgent, origin, host, requested, false);
    }

    /**
     * Gets the expiry time for content whose client asked for a specific lifetime.
     *
     * @param unlimited if the client presented a valid unlimited key, in which
     *                  case the request is not capped and "never" is honoured
     * @return the expiry time, or null if it should never expire
     */
    public Date getExpiry(String userAgent, String origin, String host, Duration requested, boolean unlimited) {
        if (unlimited && requested != null) {
            return requested.isZero() ? null : new Date(Instant.now().plus(requested).toEpochMilli());
        }

        Date configured = getExpiry(userAgent, origin, host);
        if (requested == null || requested.isZero()) {
            // "never" without a key just means "as long as allowed"
            return configured;
        }

        Date asked = new Date(Instant.now().plus(requested).toEpochMilli());
        return configured == null || asked.before(configured) ? asked : configured;
    }

    /**
     * Parses a requested lifetime, given as a whole number of minutes or "never".
     *
     * @param value the header value, may be null or blank
     * @return the lifetime, {@link Duration#ZERO} for "never", or null if none was requested
     * @throws IllegalArgumentException if the value is not a positive number of minutes
     */
    public static Duration parseRequestedLifetime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        if (value.trim().equalsIgnoreCase("never")) {
            return Duration.ZERO;
        }

        long minutes;
        try {
            minutes = Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("not a number: " + value);
        }

        if (minutes <= 0 || minutes > MAX_REQUESTED_MINUTES) {
            throw new IllegalArgumentException("out of range: " + value);
        }
        return Duration.ofMinutes(minutes);
    }

    /**
     * Checks a key against the configured unlimited keys, in constant time.
     *
     * @param key the presented key
     * @return true if it is one of the unlimited keys
     */
    public boolean isUnlimitedKey(String key) {
        byte[] presented = key.getBytes(StandardCharsets.UTF_8);
        boolean match = false;
        for (byte[] candidate : this.unlimitedKeys) {
            match |= MessageDigest.isEqual(candidate, presented);
        }
        return match;
    }

    private static Duration toDuration(long minutes) {
        // Duration.ZERO is used as a special case to mean "don't expire"
        // it is assumed that a negative number of minutes implies the same.
        return minutes > 0 ? Duration.ofMinutes(minutes) : Duration.ZERO;
    }

}
