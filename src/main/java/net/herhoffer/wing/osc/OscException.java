package net.herhoffer.wing.osc;

/**
 * Thrown when bytes on the wire are not valid OSC, or when a message cannot be
 * encoded.
 * <p>
 * Unchecked on purpose: a malformed packet is a protocol fault, not a condition
 * every caller in the chain should be forced to declare. The transport layer
 * catches it at the socket boundary and turns it into an actionable error for
 * the caller.
 */
public class OscException extends RuntimeException
{
	public OscException(String message)
	{
		super(message);
	}

	public OscException(String message, Throwable cause)
	{
		super(message, cause);
	}
}
