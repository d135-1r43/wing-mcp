package net.herhoffer.wing.mcp.console;

import net.herhoffer.wing.transport.WingValue;

/**
 * One parameter to write, and what to call it in a report.
 *
 * @param address
 *            console address to write
 * @param value
 *            what to write
 * @param label
 *            how a human refers to it, e.g. {@code low cut} or
 *            {@code threshold}
 * @param unit
 *            appended when reporting what landed, e.g. {@code Hz} or
 *            {@code dB}; may be empty
 */
public record Change(String address, WingValue value, String label, String unit)
{
	public static Change of(String address, WingValue value, String label, String unit)
	{
		return new Change(address, value, label, unit);
	}
}
