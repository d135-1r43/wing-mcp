package net.herhoffer.wing.mcp.processing;

/**
 * A channel's low-cut and high-cut filters — the starting point almost every
 * source wants.
 *
 * @param channel
 *            input channel number, 1-40
 * @param lowCut
 *            whether the low cut is on, or null to leave it alone
 * @param lowCutHz
 *            its corner frequency, 20-2000 Hz; the console snaps to its own log
 *            grid
 * @param highCut
 *            whether the high cut is on, or null to leave it alone
 * @param highCutHz
 *            its corner frequency, 50-20000 Hz
 */
public record FilterSetting(int channel, Boolean lowCut, Double lowCutHz, Boolean highCut, Double highCutHz)
{
}
