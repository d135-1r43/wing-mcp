package net.herhoffer.wing.template;

import java.time.Instant;
import java.util.List;

/**
 * A saved input list, keyed by channel number.
 * <p>
 * Channel numbers rather than sockets: a template says "channel 3 is HiHat",
 * which matches how a fader layout is thought about and survives a band
 * plugging into whatever is free.
 *
 * @param name
 *            what this template is called, e.g. {@code rockband-b}
 * @param savedAt
 *            when it was captured, for the report
 * @param channels
 *            one entry per named channel
 */
public record ChannelTemplate(String name, Instant savedAt, List<Channel> channels)
{
	/**
	 * One line of the list.
	 *
	 * @param channel
	 *            channel number, 1-40
	 * @param name
	 *            what the strip should be called
	 * @param colour
	 *            WING colour index 1-18
	 * @param icon
	 *            WING icon index
	 * @param source
	 *            the input this channel was patched to when saved — recorded so
	 *            a later diff can point out that the patching moved, not
	 *            applied by {@code apply_template}
	 */
	public record Channel(int channel, String name, int colour, int icon, String source)
	{
	}
}
