package net.herhoffer.wing.mcp.console;

import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.herhoffer.wing.schema.ParameterDescription;
import net.herhoffer.wing.schema.SchemaCache;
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

	private final SchemaCache schema;

	@Inject
	public Desk(WingClient wing, SchemaCache schema)
	{
		this.wing = wing;
		this.schema = schema;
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
		refuseWhatTheConsoleWouldNotTake(address, value);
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
	 * Refuses anything in this batch the console would not take, before any of
	 * it is sent.
	 * <p>
	 * Tools call this first so a bad line cannot leave half a desk changed.
	 * {@link #apply(List)} does it too; calling both is free, since the
	 * description is cached after the first round trip.
	 */
	public void check(List<Change> changes)
	{
		for (Change change : changes)
		{
			refuseWhatTheConsoleWouldNotTake(change.address(), change.value());
		}
	}

	/**
	 * What the console says about a parameter, for the rare case where a tool
	 * needs more than a yes or no — picking the nearest of an enumerated set of
	 * ratios, for instance.
	 */
	public Optional<ParameterDescription> describe(String address)
	{
		return schema.of(address);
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
		// Ask the console what it accepts before sending anything: it clamps
		// silently, and it ignores a
		// value of the wrong wire type without a word. Both are refused here
		// with the desk's own range.
		for (Change change : changes)
		{
			refuseWhatTheConsoleWouldNotTake(change.address(), change.value());
		}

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

	/**
	 * Refuses a value the console would not take.
	 * <p>
	 * It clamps a number outside its range without a word, and ignores a value
	 * of the wrong wire type entirely, so both are caught here against the
	 * desk's own description rather than discovered later as a setting nobody
	 * asked for. When the console will not describe the parameter, nothing is
	 * checked: validation is a courtesy, and a courtesy that fails should not
	 * stop the work.
	 */
	private void refuseWhatTheConsoleWouldNotTake(String address, WingValue value)
	{
		schema.of(address).flatMap(parameter -> parameter.reject(value)).ifPresent(complaint -> {
			throw new ToolCallException(address + ": " + complaint);
		});

		// A parameter the console did not list, on a node it did describe, does
		// not exist: a typo, or a
		// model that dropped it (C19). Writing it would simply never be
		// answered, so say so instead.
		int lastSlash = address.lastIndexOf('/');
		Map<String, ParameterDescription> node = schema.node(address.substring(0, lastSlash));
		if (!node.isEmpty() && !node.containsKey(address.substring(lastSlash + 1)))
		{
			throw new ToolCallException(address + " does not exist. " + address.substring(0, lastSlash)
				+ " has: " + String.join(", ", node.keySet()));
		}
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
		catch (WingConsoleException e)
		{
			throw new ToolCallException("The console would not say what is patched to channel " + channel
				+ ": " + e.consoleMessage(), e);
		}
	}
}
