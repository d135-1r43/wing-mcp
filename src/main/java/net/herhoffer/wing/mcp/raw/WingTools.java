package net.herhoffer.wing.mcp.raw;

import java.util.List;
import java.util.Locale;

import net.herhoffer.wing.transport.WingClient;
import net.herhoffer.wing.transport.WingConsoleException;
import net.herhoffer.wing.transport.WingReading;
import net.herhoffer.wing.transport.WingTimeoutException;
import net.herhoffer.wing.transport.WingValue;

import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.ElicitationRequest;
import io.quarkiverse.mcp.server.ElicitationResponse;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.Tool.Annotations;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Tier-1 tools: direct read and write access to any console parameter.
 * <p>
 * This is the escape hatch, not the ergonomic surface — semantic tools
 * ({@code set_channel}, {@code recall_scene}, …) come later and are what a
 * model should normally reach for. These two exist because the console's
 * parameter tree is far larger than any set of curated tools, and because they
 * are the shortest path from an LLM to a verified change on the desk.
 */
@ApplicationScoped
public class WingTools
{
	/**
	 * Writing this commits the console's state to flash. Spec C5: never in a
	 * loop, and never as a side effect of something a model thought was
	 * harmless.
	 */
	private static final String FLASH_WRITE_SUFFIX = "$savenow";

	/**
	 * Addresses that can silence or blast a room. A write here needs an
	 * explicit confirmation, so a model cannot reach them by autocompleting an
	 * address.
	 */
	private static final List<String> GUARDED_PREFIXES = List.of("/main/", "/mtx/", "/io/altsw");

	private final WingClient wing;

	@Inject
	public WingTools(WingClient wing)
	{
		this.wing = wing;
	}

	@Tool(name = "wing_get", annotations = @Annotations(title = "Read one parameter", readOnlyHint = true, destructiveHint = false, idempotentHint = true), description = """
		Read one parameter from the Behringer WING console.

		Addresses are paths into the console's parameter tree, for example /ch/1/name (channel 1 name), \
		/ch/1/fdr (fader in dB), /ch/1/mute (0 or 1), /ch/1/col (colour index), /bus/1/fdr, /main/1/fdr.
		Channels are 1-40, buses 1-16, matrices 1-8.

		Returns the console's own display text, the typed value, and for numeric parameters the raw \
		0.0-1.0 control position. Reading is always safe and changes nothing.""")
	public String wingGet(@ToolArg(description = "Console address, e.g. /ch/1/name or /ch/12/fdr") String address)
	{
		WingReading reading = read(requireAddress(address));
		// Locale.ROOT: this text goes to a model, and a decimal comma would
		// read as a list separator.
		// The typed value is only worth printing when it says something the
		// display text does not —
		// a fader reads "-oo" for -144.0 dB, but an int's text and value are
		// the same number.
		String value = reading.value().toString().equals(reading.text()) ? "" : "value %s, ".formatted(reading.value());
		return reading.normalised()
			.map(raw -> String.format(Locale.ROOT, "%s = %s (%sraw %.4f)", reading.address(), reading.text(),
				value, raw))
			.orElse("%s = %s".formatted(reading.address(), reading.text()));
	}

	@Tool(name = "wing_set", annotations = @Annotations(title = "Write one parameter", destructiveHint = false, idempotentHint = true), description = """
		Write one parameter to the Behringer WING console, then read it back to confirm it landed.

		The value is sent as text and the console converts it: "-10.5" for a fader in dB, "0" or "1" \
		for a mute, "Kick In" for a name, "OFF" for an enum. UDP gives no delivery guarantee, so the \
		read-back is the confirmation — the returned text is the console's actual state after the write.

		Refuses to write $savenow (that commits to flash). Writes to main outputs, matrices and the \
		alternative-source switch require confirm=true, because they can silence or blast a room.

		Naming a channel: the surface strip normally shows the *source*, not the channel. When \
		/ch/N/clink is 1 (the default, and the usual workflow), the strip renders the linked source's \
		name, colour and icon, so a channel list is built by writing /io/in/<grp>/<n>/name, col and \
		icon — find <grp> and <n> from /ch/N/in/conn/grp and /ch/N/in/conn/in. Writing /ch/N/name is a \
		per-channel override that stays invisible while the channel is linked. To check what the strip \
		actually shows, read the read-only /ch/N/$name, /ch/N/$col and /ch/N/$icon.

		This cannot create or save scenes: the remote protocol only recalls them. To keep a change \
		permanently, ask the operator to press SAVE on the console.""")
	public String wingSet(@ToolArg(description = "Console address, e.g. /ch/1/name or /ch/12/fdr") String address,
		@ToolArg(description = "New value as text, e.g. \"Kick In\", \"-10.5\", \"1\", \"OFF\"") String value,
		@ToolArg(description = "Only needed for /main/*, /mtx/* and /io/altsw when the client cannot ask the operator directly", required = false) //
		Boolean confirm, Elicitation elicitation)
	{
		String target = requireAddress(address);
		if (value == null)
		{
			throw new ToolCallException("A value is required; to read a parameter use wing_get.");
		}
		guard(target, confirm, elicitation);

		WingReading before = read(target);
		write(target, value);
		WingReading after = read(target);

		if (!after.text().equals(before.text()))
		{
			return "%s: \"%s\" -> \"%s\"".formatted(target, before.text(), after.text());
		}
		// Nothing moved. That is success if the parameter already held the
		// requested value, and a
		// rejected write otherwise — reporting the first as a failure sends a
		// model chasing a non-bug.
		if (alreadyHolds(after, value))
		{
			return "%s is already \"%s\"; nothing to change.".formatted(target, after.text());
		}
		return "%s is still \"%s\" — the console did not take \"%s\". Check the value is in range and of the right kind for this parameter."
			.formatted(target, after.text(), value);
	}

	private void guard(String address, Boolean confirm, Elicitation elicitation)
	{
		if (address.endsWith(FLASH_WRITE_SUFFIX))
		{
			throw new ToolCallException(
				"Refusing to write " + address + ": that commits console state to flash. "
					+ "Ask the operator to press SAVE on the console instead.");
		}
		if (GUARDED_PREFIXES.stream().noneMatch(address::startsWith))
		{
			return;
		}
		if (Boolean.TRUE.equals(confirm))
		{
			return;
		}

		// Ask the person at the desk, rather than trusting a flag the caller
		// sets for itself. A model
		// can always pass confirm=true; it cannot answer this on the operator's
		// behalf.
		if (elicitation != null && elicitation.isFormModeSupported())
		{
			ElicitationResponse answer = elicitation.requestBuilder()
				.setMessage("Write " + address + "? This is a main output or matrix — it can silence or "
					+ "blast the room.")
				.addSchemaProperty("goAhead", new ElicitationRequest.BooleanSchema("Go ahead",
					"Confirm the write to " + address, Boolean.FALSE, true))
				.build()
				.sendAndAwait();
			if (answer.actionAccepted() && Boolean.TRUE.equals(answer.content().getBoolean("goAhead")))
			{
				return;
			}
			throw new ToolCallException("The operator did not confirm the write to " + address
				+ ", so nothing was sent.");
		}

		// No way to ask: fall back to the caller stating it has confirmation.
		throw new ToolCallException("Refusing to write " + address
			+ " without confirmation: main outputs and matrices can silence or blast a room. "
			+ "Confirm with the operator, then call again with confirm=true.");
	}

	private WingReading read(String address)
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

	private void write(String address, String value)
	{
		try
		{
			wing.set(address, WingValue.of(value));
		}
		catch (WingConsoleException e)
		{
			throw new ToolCallException(
				"The console rejected the write to " + address + ": " + e.consoleMessage(), e);
		}
	}

	/**
	 * Whether the parameter already holds what was asked for.
	 * <p>
	 * Three comparisons, because the console answers in its own words: a write
	 * of "-10" reads back as "-10.0", and a fader at -144 dB reads back as
	 * "-oo". Text first, then the numbers behind the text, then the typed value
	 * the console reported alongside it.
	 */
	private static boolean alreadyHolds(WingReading reading, String requested)
	{
		String shown = reading.text().trim();
		String wanted = requested.trim();
		if (shown.equalsIgnoreCase(wanted))
		{
			return true;
		}
		Double asked = asNumber(wanted);
		if (asked == null)
		{
			return false;
		}
		Double displayed = asNumber(shown);
		if (displayed != null && Double.compare(displayed, asked) == 0)
		{
			return true;
		}
		return switch (reading.value())
		{
			case WingValue.IntValue v -> Double.compare(v.value(), asked) == 0;
			case WingValue.FloatValue v -> Double.compare(v.value(), asked) == 0;
			case WingValue.TextValue v -> false;
		};
	}

	private static Double asNumber(String text)
	{
		try
		{
			return Double.valueOf(text);
		}
		catch (NumberFormatException notANumber)
		{
			return null;
		}
	}

	private static String requireAddress(String address)
	{
		if (address == null || address.isBlank())
		{
			throw new ToolCallException("An address is required, e.g. /ch/1/name");
		}
		if (!address.startsWith("/"))
		{
			throw new ToolCallException("Addresses start with '/', e.g. /ch/1/name — got: " + address);
		}
		return address;
	}
}
