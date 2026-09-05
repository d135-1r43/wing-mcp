package net.herhoffer.wing.mcp.preamp;

/**
 * What one channel's preamp should be set to.
 *
 * @param channel
 *            input channel number, 1-40
 * @param gain
 *            gain in dB, or null to leave it alone. The console steps and
 *            clamps it — a WING Compact's local preamps move in 2.5 dB from
 *            -2.5 to 45.0 — so what lands may not be what was asked for
 * @param phantom
 *            whether 48V should be on, or null to leave it alone
 */
public record PreampSetting(int channel, Double gain, Boolean phantom)
{
}
