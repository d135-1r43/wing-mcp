package net.herhoffer.wing.transport;

import java.time.Duration;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithName;

/**
 * Where the console is and how patiently to talk to it.
 * <p>
 * Only {@code wing.ip} differs between the home LAN and a venue's isolated
 * console network, which is the whole point of keeping it in configuration.
 */
@ConfigMapping(prefix = "wing")
public interface WingConfig
{
	/**
	 * The console's IP address. A DHCP reservation or a static address is
	 * strongly preferred.
	 */
	String ip();

	/** The console's OSC port; fixed at 2223 by the protocol. */
	@WithName("osc.port")
	@WithDefault("2223")
	int oscPort();

	/** How long to wait for a reply, per attempt. */
	@WithDefault("PT0.5S")
	Duration timeout();

	/**
	 * How many times to send a read before giving up. UDP drops happen; one
	 * retry is usually enough.
	 */
	@WithDefault("2")
	int attempts();
}
