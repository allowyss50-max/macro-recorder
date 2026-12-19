/**
 * V8 co-op transport. Up to 10 game instances on one PC (one per account) talk over 127.0.0.1 only.
 *
 * <ul>
 *   <li>Discovery: each node binds the first free port of {@code Settings.coopPortBase..+9} and dials every
 *       higher port each second; one TCP connection per pair (the lower port dials).</li>
 *   <li>Wire: 4-byte length + UTF-8 JSON {@code {"t": type, "from": player, "b": body}}. Hello carries a magic
 *       string and protocol version; anything else on a port is dropped and that port skipped for 10 s.</li>
 *   <li>Group: nodes reporting the same server key. Leader = longest in the group (ties by node id).</li>
 *   <li>Heartbeat every second: server, join time, ms since the last game tick, block position, dimension.
 *       A peer silent for 10 s is dropped; a claim lapses when its holder is silent or its game has not
 *       ticked for 30 s; a member that leaves loses all its claims and locks at once.</li>
 *   <li>Claims/locks: the leader decides ({@code net.claim} / {@code net.claim_res}) and broadcasts
 *       {@code net.claim_event}; everyone mirrors the table; a new leader or new member gets {@code net.sync}.</li>
 * </ul>
 * {@link dev.buildingmod.macro.coop.net.CoopNet} is the only class that touches Minecraft.
 */
package dev.buildingmod.macro.coop.net;
