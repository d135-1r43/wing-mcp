package net.herhoffer.wing.mcp.processing;

/**
 * One band of a channel's six-band parametric EQ.
 *
 * @param band
 *            which band: {@code low}, {@code 1}, {@code 2}, {@code 3},
 *            {@code 4} or {@code high}
 * @param gainDb
 *            cut or boost, -15 to +15 dB, or null to leave it
 * @param frequencyHz
 *            centre or corner frequency, 20-20000 Hz, or null to leave it
 * @param q
 *            bandwidth, 0.44-10.0, or null to leave it
 * @param shape
 *            {@code PEQ} or {@code SHV}; only the low and high bands can be
 *            shelves
 */
public record EqBand(String band, Double gainDb, Double frequencyHz, Double q, String shape)
{
}
