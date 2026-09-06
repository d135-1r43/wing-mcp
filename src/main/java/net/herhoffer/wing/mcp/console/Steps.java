package net.herhoffer.wing.mcp.console;

import io.quarkiverse.mcp.server.Progress;
import io.quarkiverse.mcp.server.ProgressTracker;

/**
 * Saying how far along a long job is.
 * <p>
 * Reading the whole desk is a few seconds of round trips, and setting up forty
 * channels is more; going quiet for that long tells the caller nothing about
 * whether anything is happening. Progress is only sent when the client asked
 * for it — it supplies a token when it wants to hear — and always
 * fire-and-forget, because a status message must never hold up the work it is
 * describing.
 */
public final class Steps
{
	private Steps()
	{
	}

	/**
	 * @return a tracker, or {@code null} when nobody is listening or there is
	 *         only one step
	 */
	public static ProgressTracker over(Progress progress, int total, String unit)
	{
		if (progress == null || progress.token().isEmpty() || total <= 1)
		{
			return null;
		}
		return progress.trackerBuilder().setTotal(total).setDefaultStep(1)
			.setMessageBuilder(done -> "%s %s of %d".formatted(unit, done, total)).build();
	}

	/** Advances a tracker if there is one. */
	public static void advance(ProgressTracker tracker)
	{
		if (tracker != null)
		{
			tracker.advanceAndForget();
		}
	}
}
