package net.herhoffer.wing.transport;

/**
 * Thrown when the console did not answer a request within the configured
 * timeout and retries.
 * <p>
 * Its own type because it is the one failure callers routinely want to treat
 * differently: UDP gives no delivery guarantee (spec C3), so a timeout means
 * "no answer", not "the console said no".
 */
public class WingTimeoutException extends WingException
{
	private final String address;

	private final int attempts;

	public WingTimeoutException(String address, int attempts, long timeoutMillis)
	{
		super("No reply from the console for " + address + " after " + attempts + " attempt(s) of "
			+ timeoutMillis + " ms; check wing.ip, the console's OSC port and the network path");
		this.address = address;
		this.attempts = attempts;
	}

	/** The address that went unanswered. */
	public String address()
	{
		return address;
	}

	/** How many times the request was sent before giving up. */
	public int attempts()
	{
		return attempts;
	}
}
