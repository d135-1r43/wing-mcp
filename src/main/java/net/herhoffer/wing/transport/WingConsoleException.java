package net.herhoffer.wing.transport;

/**
 * Thrown when the console itself rejected a request.
 * <p>
 * The WING reports failures on the {@code /*} address rather than on the
 * address that failed — {@code NODE NOT FOUND}, {@code VALUE ERROR},
 * {@code BUFFER OVERFLOW}, {@code NODE IS NOT PAR}, {@code INCOMPLETE DATA},
 * {@code STACK EMPTY}. Surfacing that as its own type is what keeps a typo in
 * an address from looking like a dead network.
 */
public class WingConsoleException extends WingException
{
	private final String consoleMessage;

	public WingConsoleException(String address, String consoleMessage)
	{
		super("The console rejected " + address + ": " + consoleMessage);
		this.consoleMessage = consoleMessage;
	}

	/** The console's own wording, e.g. {@code NODE NOT FOUND}. */
	public String consoleMessage()
	{
		return consoleMessage;
	}
}
