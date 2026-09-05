package net.herhoffer.wing.mcp.console;

import net.herhoffer.wing.transport.WingReading;

/**
 * What actually happened to one {@link Change}.
 *
 * @param change
 *            what was asked for
 * @param landed
 *            what the console reports now
 * @param exact
 *            whether the console took the value as asked; false means it
 *            snapped to a step, clamped to a range, or refused it
 * @param attempts
 *            how many times it had to be sent
 */
public record Outcome(Change change, WingReading landed, boolean exact, int attempts)
{
	/** How to say it: "low cut 80.2 Hz (asked 80.0)". */
	public String describe()
	{
		String value = landed.text() + (change.unit().isEmpty() ? "" : " " + change.unit());
		if (exact)
		{
			return change.label() + " " + value;
		}
		return "%s %s (asked %s)".formatted(change.label(), value, change.value());
	}
}
