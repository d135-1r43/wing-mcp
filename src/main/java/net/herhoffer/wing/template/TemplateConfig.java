package net.herhoffer.wing.template;

import java.nio.file.Path;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Where band templates are kept.
 * <p>
 * Its own mapping rather than a field on the console's configuration:
 * {@code wing.ip} describes a desk, this describes a folder on disk, and
 * nothing about templates should need the console to exist.
 */
@ConfigMapping(prefix = "wing.templates")
public interface TemplateConfig
{
	/** Directory holding one JSON file per template; created on first save. */
	@WithDefault("./templates")
	Path dir();
}
