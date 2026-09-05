package net.herhoffer.wing.template;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TemplateStoreTest
{
	@TempDir
	Path directory;

	private TemplateStore store;

	@BeforeEach
	void setUp()
	{
		store = new TemplateStore(directory);
	}

	private static ChannelTemplate template(String name)
	{
		return new ChannelTemplate(name, Instant.parse("2026-09-05T18:00:00Z"),
			List.of(new ChannelTemplate.Channel(1, "Kick", 9, 12, "LCL 1"),
				new ChannelTemplate.Channel(2, "Snare", 9, 0, "LCL 2")));
	}

	@Test
	void savesAndLoadsATemplateUnchanged()
	{
		store.save(template("rockband b"));

		assertEquals(template("rockband b"), store.load("rockband b"));
	}

	@Test
	@DisplayName("the file is readable JSON, so a template can be edited by hand or kept in git")
	void writesPlainJson() throws Exception
	{
		store.save(template("rockband b"));

		String json = Files.readString(directory.resolve("rockband b.json"));

		assertTrue(json.contains("Kick"), json);
		assertTrue(json.contains("colour"), json);
		assertTrue(json.contains("2026-09-05T18:00:00Z"), json);
	}

	@Test
	void namesAreCaseInsensitive()
	{
		store.save(template("Rockband B"));

		assertTrue(store.exists("rockband b"));
		assertEquals(2, store.load("ROCKBAND B").channels().size());
	}

	@Test
	void savingAgainReplacesTheTemplate()
	{
		store.save(template("band"));
		store.save(new ChannelTemplate("band", Instant.now(), List.of()));

		assertEquals(0, store.load("band").channels().size());
		assertEquals(List.of("band"), store.names());
	}

	@Test
	void listsWhatIsSaved()
	{
		store.save(template("zulu"));
		store.save(template("alpha"));

		assertEquals(List.of("alpha", "zulu"), store.names());
	}

	@Test
	void listsNothingBeforeAnythingIsSaved()
	{
		assertEquals(List.of(), new TemplateStore(directory.resolve("not-created-yet")).names());
	}

	@Test
	@DisplayName("a missing template says which ones do exist")
	void explainsWhatIsAvailableWhenOneIsMissing()
	{
		store.save(template("rockband b"));

		TemplateException thrown = assertThrows(TemplateException.class, () -> store.load("rockband c"));

		assertTrue(thrown.getMessage().contains("rockband b"), thrown.getMessage());
	}

	@ParameterizedTest
	@ValueSource(strings = { "../escape", "/etc/passwd", "band/../..", ".hidden", "", "   ", "band.json",
		"..", "sub/band" })
	@DisplayName("a name becomes a file name, and the name comes from a model, so it is allowlisted")
	void refusesNamesThatCouldEscapeTheDirectory(String name)
	{
		assertThrows(TemplateException.class,
			() -> store.save(new ChannelTemplate(name, Instant.now(), List.of())));
		assertThrows(TemplateException.class, () -> store.load(name));
	}

	@Test
	void refusedNamesWriteNothing() throws Exception
	{
		assertThrows(TemplateException.class,
			() -> store.save(new ChannelTemplate("../escape", Instant.now(), List.of())));

		assertFalse(Files.exists(directory.getParent().resolve("escape.json")));
		try (var files = Files.list(directory))
		{
			assertEquals(0, files.count());
		}
	}

	@Test
	void acceptsTheNamesPeopleActuallyUse()
	{
		for (String name : List.of("rockband b", "Band_2", "support-act", "Set 1"))
		{
			store.save(new ChannelTemplate(name, Instant.now(), List.of()));
			assertTrue(store.exists(name), name);
		}
	}
}
