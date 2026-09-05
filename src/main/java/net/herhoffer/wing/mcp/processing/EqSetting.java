package net.herhoffer.wing.mcp.processing;

import java.util.List;

/**
 * A channel's EQ: whether it is engaged, and whichever bands are being set.
 *
 * @param channel
 *            input channel number, 1-40
 * @param on
 *            whether the EQ is engaged, or null to leave it as it is
 * @param bands
 *            the bands to change; bands not listed are left alone
 */
public record EqSetting(int channel, Boolean on, List<EqBand> bands)
{
}
