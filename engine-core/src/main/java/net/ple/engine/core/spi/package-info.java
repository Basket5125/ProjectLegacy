/**
 * Contracts between {@code engine-core} and the Android {@code engine} module (ADR-0011). The engine supplies
 * implementations backed by {@code pki}, the host-address map and its log; {@code engine-core} never depends on
 * Android, {@code pki} or {@code root} directly.
 */
package net.ple.engine.core.spi;
