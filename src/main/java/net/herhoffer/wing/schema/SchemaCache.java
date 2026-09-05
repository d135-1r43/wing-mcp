package net.herhoffer.wing.schema;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import net.herhoffer.wing.transport.WingClient;
import net.herhoffer.wing.transport.WingException;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * What the console says its parameters are, remembered.
 * <p>
 * Filled lazily, one node at a time, the first time anything asks about it: a
 * description costs a single round trip and a node's shape does not change
 * while the console is running — except where it does, which is the interesting
 * part. A dynamics node describes different parameters under different models
 * (spec C19), so {@link #forget(String)} exists for the code that changes a
 * model.
 * <p>
 * A console that will not describe a node is not an error here. Validation is a
 * courtesy — it turns a silent clamp into a sentence — and a courtesy that
 * fails should not stop the work.
 */
@ApplicationScoped
public class SchemaCache
{
	private final Map<String, Map<String, ParameterDescription>> nodes = new ConcurrentHashMap<>();

	private final WingClient wing;

	@Inject
	public SchemaCache(WingClient wing)
	{
		this.wing = wing;
	}

	/**
	 * The console's description of one parameter.
	 *
	 * @param address
	 *            a full parameter address, e.g. {@code /ch/1/dyn/thr}
	 * @return empty when the console did not describe it, or could not be asked
	 */
	public Optional<ParameterDescription> of(String address)
	{
		int lastSlash = address.lastIndexOf('/');
		if (lastSlash <= 0)
		{
			return Optional.empty();
		}
		return Optional.ofNullable(node(address.substring(0, lastSlash)).get(address.substring(lastSlash + 1)));
	}

	/**
	 * Every parameter of a node, by name; empty when the console would not say.
	 */
	public Map<String, ParameterDescription> node(String node)
	{
		return nodes.computeIfAbsent(node, this::ask);
	}

	/**
	 * Drops what was remembered about a node, for when its shape has just
	 * changed — loading a different dynamics model replaces the parameters it
	 * offers.
	 */
	public void forget(String node)
	{
		nodes.remove(node);
	}

	private Map<String, ParameterDescription> ask(String node)
	{
		try
		{
			return DescriptionParser.parse(wing.describe(node));
		}
		catch (WingException unavailable)
		{
			// The console is silent, or this is not a node. Nothing to validate
			// against; carry on.
			return Map.of();
		}
	}
}
