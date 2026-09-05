package net.herhoffer.wing.transport;

import java.net.InetSocketAddress;

import org.jboss.logging.Logger;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;

/**
 * Wires {@link OscWingClient} from configuration and closes its socket on
 * shutdown.
 * <p>
 * The client itself stays a plain object with an explicit constructor, so it
 * can be unit-tested against a fake console without a container. This is the
 * only place that knows about CDI.
 */
@ApplicationScoped
public class WingClientProducer
{
	private static final Logger LOG = Logger.getLogger(WingClientProducer.class);

	@Produces
	@ApplicationScoped
	public WingClient wingClient(WingConfig config)
	{
		InetSocketAddress console = new InetSocketAddress(config.ip(), config.oscPort());
		LOG.infof("Talking to the WING at %s (timeout %s, %d attempts)", console, config.timeout(),
			config.attempts());
		return new OscWingClient(console, config.timeout(), config.attempts());
	}

	public void close(@Disposes WingClient client)
	{
		client.close();
	}
}
