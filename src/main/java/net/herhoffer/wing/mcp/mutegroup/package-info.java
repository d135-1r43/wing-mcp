/**
 * Mute groups: naming them, putting channels in them, and muting them.
 * <p>
 * Membership is not where the parameter tree suggests. A channel has no
 * mute-group field and the {@code /mgrp} node lists only names and mute states;
 * what actually records membership is the channel's <em>tag</em> string —
 * {@code #M1}, or {@code #M2,#M3} for several — which the manual never connects
 * to mute groups at all. Found by assigning a channel on the surface and
 * reading back what changed (spec C21).
 */
package net.herhoffer.wing.mcp.mutegroup;
