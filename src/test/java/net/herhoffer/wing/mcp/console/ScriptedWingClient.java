package net.herhoffer.wing.mcp.console;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.herhoffer.wing.transport.WingClient;
import net.herhoffer.wing.transport.WingConsoleException;
import net.herhoffer.wing.transport.WingReading;
import net.herhoffer.wing.transport.WingTimeoutException;
import net.herhoffer.wing.transport.WingValue;

/**
 * A {@link WingClient} that remembers what it was told, so a tool test can
 * assert on it.
 * <p>
 * The tools are tested against this rather than a socket: at this layer the
 * question is what the model is told and what it is stopped from doing. The
 * datagram behaviour underneath has its own tests against a real fake console.
 */
public final class ScriptedWingClient implements WingClient
{
	public final Map<String, WingReading> state = new HashMap<>();

	public final List<String> writes = new ArrayList<>();

	/**
	 * Read-only console fields that follow another address, the way $name
	 * follows its source.
	 */
	private final Map<String, String> mirrors = new HashMap<>();

	public boolean ignoreWrites;

	/** Swallow this many upcoming writes, the way UDP loses a datagram. */
	public int dropWrites;

	/**
	 * Round floats down to this grid on write, the way a stepped preamp does.
	 */
	private float snapTo;

	public boolean timeout;

	public String fault;

	/**
	 * Makes {@code alias} report whatever {@code target} holds, like
	 * /ch/N/$name and its source.
	 */
	/**
	 * Makes float writes snap to a grid, the way the console's stepped gain
	 * does.
	 */
	public void snapFloatsTo(float step)
	{
		snapTo = step;
	}

	/**
	 * Seeds a float parameter, which the console reports as display text plus a
	 * typed value.
	 */
	public void putFloat(String address, float value)
	{
		state.put(address, new WingReading(address, Float.toString(value), WingValue.of(value), 0.0f));
	}

	public void mirror(String alias, String target)
	{
		mirrors.put(alias, target);
	}

	public static WingReading reading(String address, String text)
	{
		return new WingReading(address, text, WingValue.of(text), null);
	}

	/**
	 * Seeds a numeric parameter, which the console reports as display text plus
	 * a typed value.
	 */
	public void putInt(String address, int value)
	{
		state.put(address, new WingReading(address, Integer.toString(value), WingValue.of(value), 0.0f));
	}

	@Override
	public WingReading get(String address)
	{
		if (timeout)
		{
			throw new WingTimeoutException(address, 2, 500);
		}
		if (fault != null)
		{
			throw new WingConsoleException(address, fault);
		}
		String mirrored = mirrors.get(address);
		if (mirrored != null)
		{
			// Keep the target's type: $col mirrors an int, and a caller will
			// ask for it as one.
			WingReading target = state.get(mirrored);
			return target == null ? reading(address, "")
				: new WingReading(address, target.text(), target.value(), target.normalised().orElse(null));
		}
		WingReading reading = state.get(address);
		if (reading == null)
		{
			throw new WingConsoleException(address, "NODE NOT FOUND");
		}
		return reading;
	}

	@Override
	public void set(String address, WingValue value)
	{
		writes.add(address + "=" + value);
		if (dropWrites > 0)
		{
			dropWrites--;
			return;
		}
		if (!ignoreWrites)
		{
			// Keep the value's own type: the console reports an int as an int,
			// not as text. Names get
			// truncated at 16 characters, the way the real console does.
			WingValue stored = value;
			if (value instanceof WingValue.TextValue text && address.endsWith("/name"))
			{
				stored = WingValue.of(truncate(text.value()));
			}
			else if (value instanceof WingValue.FloatValue number && snapTo > 0)
			{
				stored = WingValue.of((float)(Math.floor(number.value() / snapTo) * snapTo));
			}
			state.put(address, new WingReading(address, stored.toString(), stored,
				stored instanceof WingValue.TextValue ? null : 0.0f));
		}
	}

	private static String truncate(String name)
	{
		return name.length() <= 16 ? name : name.substring(0, 16);
	}

	/**
	 * What each node reports when asked to describe itself, keyed by node
	 * address.
	 */
	private final Map<String, String> descriptions = new HashMap<>();

	/**
	 * Makes a node report exactly these parameter names, the way a dynamics
	 * model decides its own.
	 */
	public void describes(String node, String... parameters)
	{
		descriptions.put(node, String.join("\n", parameters));
	}

	@Override
	public String describe(String node)
	{
		String description = descriptions.get(node);
		if (description == null)
		{
			throw new WingTimeoutException(node, 2, 500);
		}
		return description;
	}

	@Override
	public String dump(String node)
	{
		throw new UnsupportedOperationException("not used by these tools yet");
	}

	@Override
	public void close()
	{
	}
}
