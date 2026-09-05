package net.herhoffer.wing.mcp;

/**
 * One line of a channel list: what a channel should be called, and optionally
 * how it should look.
 *
 * @param channel
 *            input channel number, 1-40
 * @param name
 *            what to call it, up to 16 characters — the console truncates
 *            beyond that
 * @param color
 *            WING colour index 1-18, or null to leave the colour alone
 * @param icon
 *            WING icon index 0-999, or null to leave the icon alone
 */
public record ChannelLabel(int channel, String name, Integer color, Integer icon)
{
}
