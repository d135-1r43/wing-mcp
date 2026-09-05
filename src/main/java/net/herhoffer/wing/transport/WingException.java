package net.herhoffer.wing.transport;

/**
 * Thrown when talking to the console fails: socket errors, malformed replies,
 * wrong value types.
 * <p>
 * Unchecked, like {@link net.herhoffer.wing.osc.OscException}, which it wraps
 * at the socket boundary so callers above see one transport-level failure type
 * instead of protocol internals.
 */
public class WingException extends RuntimeException
{
	public WingException(String message)
	{
		super(message);
	}

	public WingException(String message, Throwable cause)
	{
		super(message, cause);
	}
}
