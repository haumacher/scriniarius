/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
/**
 * Keeps a user signed in on a device.
 *
 * <p>
 * Whoever ticks "Stay signed in on this device" on the login form gets a cookie with a secret, of
 * which the account keeps the hash ({@link de.haumacher.scriniarius.remember.RememberDeviceStep}).
 * When the session is gone, {@link de.haumacher.scriniarius.remember.RememberedDeviceFilter} signs
 * the user in with it.
 * </p>
 */
package de.haumacher.scriniarius.remember;
