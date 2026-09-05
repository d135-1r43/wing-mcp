package net.herhoffer.wing.mcp;

import net.herhoffer.wing.transport.WingClient;
import net.herhoffer.wing.transport.WingConsoleException;
import net.herhoffer.wing.transport.WingReading;
import net.herhoffer.wing.transport.WingTimeoutException;
import net.herhoffer.wing.transport.WingValue;

import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * The console as the tools use it: reads and writes, with transport failures
 * turned into something a model can act on.
 * <p>
 * One place for that translation, so every tool explains a silent console or a
 * rejected address the same way, and so no tool has to know what a
 * {@code WingTimeoutException} is.
 */
@ApplicationScoped
class Desk
{
	@Inject
	WingClient wing;

	WingReading read(String address)
	{
		try
		{
			return wing.get(address);
		}
		catch (WingTimeoutException e)
		{
			throw new ToolCallException("The console did not answer for " + address
				+ ". It may be off, on another network, or the address may not exist.", e);
		}
		catch (WingConsoleException e)
		{
			throw new ToolCallException("The console rejected " + address + ": " + e.consoleMessage()
				+ ". Check the address against the parameter tree.", e);
		}
	}

	void write(String address, WingValue value)
	{
		try
		{
			wing.set(address, value);
		}
		catch (WingConsoleException e)
		{
			throw new ToolCallException(
				"The console rejected the write to " + address + ": " + e.consoleMessage(), e);
		}
	}

	/**
	 * Which input a channel is fed from, so source-level parameters can be
	 * addressed.
	 */
	InputSource sourceOf(int channel)
	{
		try
		{
			return InputSource.of(wing, channel);
		}
		catch (WingTimeoutException e)
		{
			throw new ToolCallException("The console did not answer when asked what is patched to channel "
				+ channel + ". It may be off or on another network.", e);
		}
	}
}
