package net.herhoffer.wing.mcp.send;

import net.herhoffer.wing.mcp.console.Change;
import net.herhoffer.wing.mcp.console.Desk;
import net.herhoffer.wing.mcp.console.Outcome;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import net.herhoffer.wing.transport.WingValue;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Monitor sends: what each musician hears in their wedge.
 * <p>
 * Sixteen buses times forty channels is a lot of small, known-in-advance
 * decisions made by hand before a band plays, which is exactly the work worth
 * handing over.
 */
@ApplicationScoped
public class SendTools
{
	private static final int FIRST_CHANNEL = 1;

	private static final int LAST_CHANNEL = 40;

	private static final int FIRST_BUS = 1;

	private static final int LAST_BUS = 16;

	private static final double SILENT_DB = -144.0;

	private static final double LOUDEST_DB = 10.0;

	private static final List<String> MODES = List.of("PRE", "POST", "GRP");

	private final Desk desk;

	@Inject
	public SendTools(Desk desk)
	{
		this.desk = desk;
	}

	@Tool(name = "set_sends", description = """
		Set how much of each channel goes to a bus — "give the drummer kick, snare and a little \
		overheads in wedge 3".

		Buses are 1-16. Level is in dB from -144 (silent) to +10; -oo means off. A level alone does not \
		enable a send: set on as well the first time a channel is put into a wedge.

		Mode is PRE, POST or GRP. Monitor wedges normally want PRE, so a musician's mix does not move \
		when the front-of-house fader does; leave mode out to keep what is set.

		This changes what people hear in their ears and wedges. Read it back with read_sends to check \
		before a band walks on, and use dry_run to see the plan first.""")
	public String setSends(
		@ToolArg(description = "Sends to set: channel, bus, and any of level_db, on, mode, pan") //
		List<SendSetting> sends,
		@ToolArg(description = "Report what would be written without sending anything", required = false) //
		Boolean dryRun)
	{
		if (sends == null || sends.isEmpty())
		{
			throw new ToolCallException("Nothing to set. Pass a list like "
				+ "[{\"channel\":1,\"bus\":3,\"levelDb\":-8,\"on\":true,\"mode\":\"PRE\"}]");
		}
		sends.forEach(SendTools::validate);

		List<String> report = new ArrayList<>(sends.size());
		for (SendSetting send : sends)
		{
			List<Change> changes = changesFor(send);
			if (Boolean.TRUE.equals(dryRun))
			{
				report.add("ch %d -> bus %d: would set %s".formatted(send.channel(), send.bus(),
					changes.stream().map(change -> change.label() + " " + change.value())
						.collect(Collectors.joining(", "))));
				continue;
			}
			List<Outcome> outcomes = desk.apply(changes);
			String retried = outcomes.stream().anyMatch(outcome -> outcome.attempts() > 1)
				? " (a datagram was lost and resent)"
				: "";
			report.add("ch %d -> bus %d: %s%s".formatted(send.channel(), send.bus(),
				outcomes.stream().map(Outcome::describe).collect(Collectors.joining(", ")), retried));
		}
		return String.join("\n", report);
	}

	@Tool(name = "read_sends", description = """
		Read what is going into a bus — "what is in wedge 3?".

		Lists every named channel whose send to that bus is enabled, with its level and mode, so a \
		monitor mix can be checked without walking to the console. Reads only; changes nothing.

		Pass include_off to see the channels that are routed to the bus but switched off as well.""")
	public String readSends(@ToolArg(description = "Bus number, 1-16") int bus,
		@ToolArg(description = "Include sends that are switched off", required = false) //
		Boolean includeOff)
	{
		requireBus(bus);

		List<String> rows = new ArrayList<>();
		int named = 0;
		for (int channel = FIRST_CHANNEL; channel <= LAST_CHANNEL; channel++)
		{
			String name = desk.read("/ch/" + channel + "/$name").text();
			if (name.isBlank())
			{
				continue;
			}
			named++;
			String node = "/ch/" + channel + "/send/" + bus + "/";
			boolean on = desk.read(node + "on").asInt() == 1;
			if (!on && !Boolean.TRUE.equals(includeOff))
			{
				continue;
			}
			String level = desk.read(node + "lvl").text();
			String mode = desk.read(node + "mode").text();
			rows.add("  ch %2d  %-18s %7s %-5s%s".formatted(channel, "\"" + name + "\"",
				"-oo".equals(level) ? "-oo" : level + " dB", mode, on ? "" : "  (off)"));
		}

		if (rows.isEmpty())
		{
			return "Nothing is going to bus %d from any named channel.".formatted(bus);
		}
		return "bus %d, from %d of %d named channels:%n%s".formatted(bus, rows.size(), named,
			String.join("\n", rows));
	}

	private static List<Change> changesFor(SendSetting send)
	{
		String node = "/ch/" + send.channel() + "/send/" + send.bus() + "/";
		List<Change> changes = new ArrayList<>(4);
		if (send.on() != null)
		{
			changes.add(Change.of(node + "on", WingValue.of(send.on() ? 1 : 0), "send", ""));
		}
		if (send.mode() != null)
		{
			changes.add(Change.of(node + "mode", WingValue.of(send.mode().toUpperCase(Locale.ROOT)), "mode",
				""));
		}
		if (send.levelDb() != null)
		{
			changes.add(Change.of(node + "lvl", WingValue.of(send.levelDb().floatValue()), "level", "dB"));
		}
		if (send.pan() != null)
		{
			changes.add(Change.of(node + "pan", WingValue.of(send.pan().floatValue()), "pan", ""));
		}
		return changes;
	}

	private static void validate(SendSetting send)
	{
		if (send.channel() < FIRST_CHANNEL || send.channel() > LAST_CHANNEL)
		{
			throw new ToolCallException("Channel " + send.channel() + " does not exist; channels are "
				+ FIRST_CHANNEL + "-" + LAST_CHANNEL + ".");
		}
		requireBus(send.bus());
		if (send.levelDb() == null && send.on() == null && send.mode() == null && send.pan() == null)
		{
			throw new ToolCallException("Channel " + send.channel() + " to bus " + send.bus()
				+ " has nothing to set.");
		}
		if (send.levelDb() != null && (send.levelDb() < SILENT_DB || send.levelDb() > LOUDEST_DB))
		{
			throw new ToolCallException(String.format(Locale.ROOT,
				"Send level %.1f dB is out of range for channel %d; it runs %.1f to %.1f dB. The console "
					+ "silently clamps out-of-range values, so this is refused rather than sent.",
				send.levelDb(), send.channel(), SILENT_DB, LOUDEST_DB));
		}
		if (send.mode() != null && !MODES.contains(send.mode().toUpperCase(Locale.ROOT)))
		{
			throw new ToolCallException("\"" + send.mode() + "\" is not a send mode; use PRE, POST or GRP.");
		}
		if (send.pan() != null && (send.pan() < -100 || send.pan() > 100))
		{
			throw new ToolCallException("Pan runs -100 to +100, not " + send.pan() + ".");
		}
	}

	private static void requireBus(int bus)
	{
		if (bus < FIRST_BUS || bus > LAST_BUS)
		{
			throw new ToolCallException(
				"Bus " + bus + " does not exist; buses are " + FIRST_BUS + "-" + LAST_BUS + ".");
		}
	}
}
