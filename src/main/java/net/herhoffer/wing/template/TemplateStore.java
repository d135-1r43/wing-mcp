package net.herhoffer.wing.template;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Reads and writes templates as JSON files, one per template, in a configured
 * directory.
 */
@ApplicationScoped
public class TemplateStore
{
	private static final String SUFFIX = ".json";

	/**
	 * Names are turned into file names, so anything that could escape the
	 * directory is refused.
	 */
	private static final String ALLOWED_NAME = "[A-Za-z0-9][A-Za-z0-9 _-]{0,63}";

	private final Path directory;

	private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule())
		.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).enable(SerializationFeature.INDENT_OUTPUT);

	@Inject
	public TemplateStore(TemplateConfig config)
	{
		this(config.dir());
	}

	/** For tests and anything that wants to point at a directory directly. */
	public TemplateStore(Path directory)
	{
		this.directory = directory;
	}

	public void save(ChannelTemplate template)
	{
		Path file = fileFor(template.name());
		try
		{
			Files.createDirectories(directory);
			json.writeValue(file.toFile(), template);
		}
		catch (IOException e)
		{
			throw new TemplateException("Could not write the template to " + file, e);
		}
	}

	/**
	 * @throws TemplateException
	 *             if no template of that name exists, or the file cannot be
	 *             read
	 */
	public ChannelTemplate load(String name)
	{
		Path file = fileFor(name);
		if (!Files.isRegularFile(file))
		{
			throw new TemplateException("There is no template called \"" + name + "\". " + describeAvailable());
		}
		try
		{
			return json.readValue(file.toFile(), ChannelTemplate.class);
		}
		catch (IOException e)
		{
			throw new TemplateException("Could not read the template at " + file, e);
		}
	}

	public boolean exists(String name)
	{
		return Files.isRegularFile(fileFor(name));
	}

	/** Every template name on disk, alphabetically. */
	public List<String> names()
	{
		if (!Files.isDirectory(directory))
		{
			return List.of();
		}
		try (Stream<Path> files = Files.list(directory))
		{
			return files.map(file -> file.getFileName().toString()).filter(file -> file.endsWith(SUFFIX))
				.map(file -> file.substring(0, file.length() - SUFFIX.length())).sorted().toList();
		}
		catch (IOException e)
		{
			throw new UncheckedIOException("Could not list templates in " + directory, e);
		}
	}

	/** Where templates are kept, for reports and error messages. */
	public Path directory()
	{
		return directory;
	}

	private Path fileFor(String name)
	{
		return directory.resolve(validated(name) + SUFFIX);
	}

	/**
	 * A template name becomes a file name, and the name arrives from a model,
	 * so it is checked against a strict allowlist rather than merely scanned
	 * for {@code ..} — no separators, no dots, no surprises.
	 */
	private static String validated(String name)
	{
		if (name == null || !name.trim().matches(ALLOWED_NAME))
		{
			throw new TemplateException("\"" + name + "\" is not a usable template name. Use letters, "
				+ "digits, spaces, dashes and underscores, starting with a letter or digit.");
		}
		return name.trim().toLowerCase(Locale.ROOT);
	}

	private String describeAvailable()
	{
		List<String> available = names();
		return available.isEmpty() ? "There are no templates saved yet in " + directory + "."
			: "Saved templates: " + String.join(", ", available) + ".";
	}
}
