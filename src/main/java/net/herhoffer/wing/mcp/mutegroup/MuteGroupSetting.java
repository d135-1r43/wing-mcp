package net.herhoffer.wing.mcp.mutegroup;

import java.util.List;

/**
 * What one mute group should be called and who should be in it.
 *
 * @param group
 *            mute group number, 1-8
 * @param name
 *            what to call it, or null to leave the name alone
 * @param channels
 *            exactly the channels that should be in this group, or null to
 *            leave membership alone. Channels in the group but not listed are
 *            taken out of it
 */
public record MuteGroupSetting(int group, String name, List<Integer> channels)
{
}
