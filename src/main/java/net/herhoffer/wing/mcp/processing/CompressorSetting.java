package net.herhoffer.wing.mcp.processing;

/**
 * A channel's compressor. Every field is optional; what is left out is left
 * alone.
 *
 * @param channel
 *            input channel number, 1-40
 * @param on
 *            whether the compressor is engaged
 * @param thresholdDb
 *            where it starts working, -60 to 0 dB
 * @param ratio
 *            how hard it works; the console offers fixed ratios and picks the
 *            nearest
 * @param attackMs
 *            0-120 ms
 * @param releaseMs
 *            4-4000 ms
 * @param makeupDb
 *            output gain, -6 to +12 dB
 * @param model
 *            the emulation to use, e.g. {@code COMP}, {@code LA}, {@code 76LA},
 *            {@code RED3}
 */
public record CompressorSetting(int channel, Boolean on, Double thresholdDb, Double ratio, Double attackMs,
	Double releaseMs, Double makeupDb, String model)
{
}
