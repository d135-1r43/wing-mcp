package net.herhoffer.wing.transport;

import java.util.Objects;
import java.util.Optional;

/**
 * What the console answers when a parameter is read.
 * <p>
 * The WING never replies with a bare value. Per the remote protocol (v3.1,
 * "Reading (Get) Parameter and Node data") it returns {@code ,s} for strings
 * and enums, {@code ,sff} for floats and {@code ,sfi} for ints — always the
 * console's own display text first, then, for numbers, the raw {@code 0.0..1.0}
 * position and the actual value. {@code /ch/1/fdr} for instance answers
 * {@code -oo, 0.0, -144.0}.
 * <p>
 * All three parts are worth keeping: {@link #text()} is exactly what the
 * surface shows and is the most useful thing to hand an LLM, {@link #value()}
 * is the typed value to compute with, and {@link #normalised()} is the
 * fader-travel position needed to move a control proportionally.
 */
public final class WingReading
{
	private final String address;

	private final String text;

	private final WingValue value;

	private final Float normalised;

	/**
	 * @param normalised
	 *            the raw 0..1 position, or {@code null} for strings and enums,
	 *            which have none
	 */
	public WingReading(String address, String text, WingValue value, Float normalised)
	{
		this.address = Objects.requireNonNull(address, "address");
		this.text = Objects.requireNonNull(text, "text");
		this.value = Objects.requireNonNull(value, "value");
		this.normalised = normalised;
	}

	public String address()
	{
		return address;
	}

	/**
	 * The console's own display form, e.g. {@code -oo}, {@code -10.5} or
	 * {@code LCL}.
	 */
	public String text()
	{
		return text;
	}

	public WingValue value()
	{
		return value;
	}

	/** The raw 0..1 position; empty for strings and enums. */
	public Optional<Float> normalised()
	{
		return Optional.ofNullable(normalised);
	}

	public int asInt()
	{
		return value.asInt();
	}

	public float asFloat()
	{
		return value.asFloat();
	}

	public String asText()
	{
		return value.asText();
	}

	@Override
	public boolean equals(Object other)
	{
		return other instanceof WingReading that && address.equals(that.address) && text.equals(that.text)
			&& value.equals(that.value) && Objects.equals(normalised, that.normalised);
	}

	@Override
	public int hashCode()
	{
		return Objects.hash(address, text, value, normalised);
	}

	@Override
	public String toString()
	{
		return address + " = " + text + (normalised == null ? "" : " (raw " + normalised + ")");
	}
}
