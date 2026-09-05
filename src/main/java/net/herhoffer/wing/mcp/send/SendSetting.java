package net.herhoffer.wing.mcp.send;

/**
 * How much of one channel goes to one bus — a musician's wedge, or an effect.
 *
 * @param channel
 *            input channel number, 1-40
 * @param bus
 *            bus number, 1-16
 * @param levelDb
 *            send level, -144 (silent) to +10 dB, or null to leave it
 * @param on
 *            whether the send is enabled, or null to leave it. Setting a level
 *            does not enable a send
 * @param mode
 *            {@code PRE}, {@code POST} or {@code GRP}; monitor wedges normally
 *            want PRE, so the musician's mix does not move when the
 *            front-of-house fader does
 * @param pan
 *            -100 to +100, or null to leave it
 */
public record SendSetting(int channel, int bus, Double levelDb, Boolean on, String mode, Double pan)
{
}
