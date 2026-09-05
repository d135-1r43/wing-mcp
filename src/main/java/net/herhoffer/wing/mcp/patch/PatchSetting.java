package net.herhoffer.wing.mcp.patch;

/**
 * Which input a channel should be fed from.
 *
 * @param channel
 *            input channel number, 1-40
 * @param group
 *            connection group: LCL, AUX, A, B, C, SC, USB, CRD, MOD, PLAY, AES,
 *            USR, OSC, BUS, MAIN, MTX, or OFF to unpatch
 * @param input
 *            socket number within that group, 1-64; ignored when the group is
 *            OFF
 */
public record PatchSetting(int channel, String group, Integer input)
{
}
