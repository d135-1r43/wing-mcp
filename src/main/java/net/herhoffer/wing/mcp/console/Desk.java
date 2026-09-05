package net.herhoffer.wing.mcp.console;

import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.List;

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
public class Desk
{
	private static final int WRITE_ATTEMPTS = 3;

	/**
	 * How far off "as asked" may be. Relative, because the console's grids are
	 * logarithmic: 400 Hz comes back as 399.1, which is the same setting, while
	 * a low cut asked at 5 kHz coming back as 2 kHz is a clamp worth reporting.
	 * The absolute floor covers values near zero.
	 */
	private static final double RELATIVE_TOLERANCE = 0.01;

	private static final double ABSOLUTE_TOLERANCE = 0.01;

	/**
	 * Tight enough to catch a real mismatch, loose enough for float
	 * round-tripping.
	 */
	private final WingClient wing;

	@Inject
	public Desk(WingClient wing)
	{
		this.wing = wing;
	}

	public WingReading read(String address)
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

	public void write(String address, WingValue value)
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
	 * Writes a set of parameters, reads each back, and resends the ones that
	 * did not arrive.
	 * <p>
	 * Roughly one write in ten is lost on a quiet LAN, so nothing is trusted
	 * until it has been read back. A value that changed but not to what was
	 * asked for was snapped to a step or clamped to a range — the console does
	 * that silently — and is reported rather than retried into the ground; a
	 * value that did not move at all is retried, since a lost datagram is the
	 * likelier explanation.
	 */
	public List<Outcome> apply(List<Change> changes)
	{
		List<Outcome> outcomes = new ArrayList<>(changes.size());
		for (Change change : changes)
		{
			outcomes.add(applyOne(change));
		}
		return outcomes;
	}

	private Outcome applyOne(Change change)
	{
		WingReading landed = null;
		for (int attempt = 1; attempt <= WRITE_ATTEMPTS; attempt++)
		{
			write(change.address(), change.value());
			landed = read(change.address());
			if (matches(landed, change))
			{
				return new Outcome(change, landed, true, attempt);
			}
		}
		return new Outcome(change, landed, false, WRITE_ATTEMPTS);
	}

	/**
	 * Whether the console took the value as asked. Floats allow for the noise
	 * of a stepped control.
	 */
	private static boolean matches(WingReading landed, Change change)
	{
		return switch (change.value())
		{
			case WingValue.IntValue wanted -> landed.value() instanceof WingValue.IntValue got
				&& got.value() == wanted.value();
			case WingValue.TextValue wanted -> landed.text().equalsIgnoreCase(wanted.value());
			case WingValue.FloatValue wanted -> landed.value() instanceof WingValue.FloatValue got
				&& Math.abs(got.value() - wanted.value()) <= Math.max(ABSOLUTE_TOLERANCE,
					RELATIVE_TOLERANCE * Math.abs(wanted.value()));
		};
	}

	/** Which parameters a node currently exposes, by name. */
	public Set<String> parametersOf(String node)
	{
		try
		{
			return wing.describe(node).lines().map(String::trim).filter(line -> !line.isEmpty())
				.map(line -> line.split("\\s+")[0]).collect(Collectors.toSet());
		}
		catch (WingTimeoutException e)
		{
			throw new ToolCallException("The console did not answer when asked what " + node
				+ " contains. It may be off or on another network.", e);
		}
	}

	/**
	 * Which input a channel is fed from, so source-level parameters can be
	 * addressed.
	 */
	public InputSource sourceOf(int channel)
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
