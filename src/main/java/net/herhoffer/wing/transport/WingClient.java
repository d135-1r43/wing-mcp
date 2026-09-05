package net.herhoffer.wing.transport;

/**
 * Read and write single console parameters, whatever protocol carries them.
 * <p>
 * The contract everything above the transport depends on. It is deliberately
 * narrow and free of OSC types: v1 speaks OSC/UDP ({@link OscWingClient}), v2
 * will speak the native binary protocol on TCP :2222, and nothing above this
 * interface should be able to tell the difference.
 * <p>
 * Semantics such as "set a channel's source" or "recall a scene" belong a layer
 * up; this interface only knows addresses and values. Implementations are
 * expected to be thread-safe.
 */
public interface WingClient extends AutoCloseable
{
	/**
	 * Reads one parameter and waits for the console's reply.
	 *
	 * @param address
	 *            console address, e.g. {@code /ch/1/name}
	 * @throws WingTimeoutException
	 *             if the console does not answer within the configured timeout
	 *             and retries
	 * @throws WingConsoleException
	 *             if the console rejects the address
	 * @throws WingException
	 *             if the reply cannot be understood
	 */
	WingReading get(String address);

	/**
	 * Writes one parameter. Fire-and-forget: UDP gives no delivery guarantee
	 * (spec C3) and the console sends no acknowledgement, so read back with
	 * {@link #get(String)} when a write must be confirmed.
	 *
	 * @throws WingException
	 *             if the message cannot be sent
	 */
	void set(String address, WingValue value);

	/**
	 * Requests a node dump ({@code ,s *}) and returns the console's raw reply
	 * text.
	 * <p>
	 * Parsing that text into a parameter tree is a concern for the layer above;
	 * the transport hands it over untouched.
	 *
	 * @param node
	 *            node address, e.g. {@code /ch/1}
	 * @throws WingTimeoutException
	 *             if the console does not answer
	 */
	String dump(String node);

	/** Releases the socket. Idempotent. */
	@Override
	void close();
}
