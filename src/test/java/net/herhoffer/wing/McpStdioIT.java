package net.herhoffer.wing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import net.herhoffer.wing.transport.FakeWing;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkiverse.mcp.server.test.McpAssured;
import io.vertx.core.json.JsonObject;
import io.quarkiverse.mcp.server.test.McpAssured.McpStdioTestClient;

/**
 * The whole server, over real stdio, against a fake console.
 * <p>
 * This is the only test that exercises what an MCP client actually gets: the
 * packaged application is launched as a subprocess, spoken to in
 * newline-delimited JSON-RPC, and pointed at a UDP responder on loopback
 * instead of a desk. Everything in between — JSON schema generation, CDI
 * wiring, configuration, the OSC codec, the retry loop — is the real thing.
 * <p>
 * Runs under failsafe, after the jar is built, and needs no hardware.
 */
class McpStdioIT
{
	private FakeWing console;

	private McpStdioTestClient client;

	@BeforeEach
	void startConsoleAndServer()
	{
		console = FakeWing.start();
		client = McpAssured.newStdioClient()
			.setCommand(command("-Dwing.ip=127.0.0.1",
				"-Dwing.osc.port=" + console.endpoint().getPort()))
			.setWorkingDirectory(Path.of(System.getProperty("user.dir")))
			.build()
			.connect();
	}

	/**
	 * The packaged jar, or the native executable named by
	 * {@code -Dwing.executable} so that a release binary passes the same test.
	 */
	private static String[] command(String... settings)
	{
		String executable = System.getProperty("wing.executable");
		if (executable != null)
		{
			return Stream.concat(Stream.of(Path.of(executable).toAbsolutePath().toString()),
				Stream.of(settings)).toArray(String[]::new);
		}
		return Stream.of(Stream.of("java"), Stream.of(settings),
			Stream.of("-jar", "target/quarkus-app/quarkus-run.jar"))
			.flatMap(part -> part).toArray(String[]::new);
	}

	@AfterEach
	void stop()
	{
		if (client != null)
		{
			client.disconnect();
		}
		if (console != null)
		{
			console.close();
		}
	}

	@Test
	@DisplayName("every tool the server advertises is there, with a schema")
	void advertisesItsTools()
	{
		client.when().toolsList(page -> {
			List<String> names = page.tools().stream().map(tool -> tool.name()).sorted().toList();
			assertEquals(List.of("label_channels", "mute_group", "read_channels", "read_mute_groups",
				"read_sends", "set_compressor", "set_eq", "set_filters", "set_mute_groups", "set_patch",
				"set_preamp", "set_sends", "wing_get", "wing_set"), names);
		}).thenAssertResults();
	}

	@Test
	@DisplayName("a client is told which tools are safe, and what the desk's rules are")
	void advertisesHintsAndInstructions()
	{
		client.when().toolsList(page -> {
			for (var tool : page.tools())
			{
				var hints = tool.annotations()
					.orElseThrow(() -> new AssertionError(tool.name() + " has no annotations"));
				assertNotNull(hints.title(), tool.name() + " has no title");
				assertEquals(tool.name().startsWith("read_") || tool.name().equals("wing_get"),
					hints.readOnlyHint(), tool.name() + " is misreported as read-only or not");
				// Everything here sets a value; nothing deletes, and repeating
				// a call changes nothing
				// further. The defaults would claim otherwise.
				assertFalse(hints.destructiveHint(), tool.name() + " is not destructive");
				assertTrue(hints.idempotentHint(), tool.name() + " is idempotent");
			}
		}).thenAssertResults();
	}

	@Test
	@DisplayName("a read goes out as OSC and comes back as text a model can use")
	void readsAParameter()
	{
		console.replyWithText("/ch/1/name", "Kick");

		client.when().toolsCall("wing_get", Map.of("address", "/ch/1/name"), response -> {
			assertFalse(response.isError());
			assertEquals("/ch/1/name = Kick", response.firstContent().asText().text());
		}).thenAssertResults();
	}

	@Test
	@DisplayName("a guarded write is refused before it reaches the console")
	void refusesAGuardedWriteWithoutConfirmation()
	{
		client.when()
			.toolsCall("wing_set", Map.of("address", "/main/1/fdr", "value", "-10"), response -> {
				assertTrue(response.isError());
				assertTrue(response.firstContent().asText().text().contains("confirm=true"));
			}).thenAssertResults();
		assertEquals(List.of(), console.received(), "nothing may reach the desk");
	}

	@Test
	@DisplayName("labelling writes to the patched source and confirms on what the strip shows")
	void labelsAChannel()
	{
		console.replyWithText("/ch/1/in/conn/grp", "LCL");
		console.replyWithInt("/ch/1/in/conn/in", "1", 0.0f, 0);
		console.replyWithText("/io/in/LCL/1/name", "Kick");
		console.replyWithInt("/io/in/LCL/1/col", "9", 0.5f, 8);
		console.replyWithText("/ch/1/$name", "Kick");
		console.replyWithInt("/ch/1/$col", "9", 0.5f, 8);

		client.when()
			.toolsCall("label_channels",
				Map.of("labels", List.of(Map.of("channel", 1, "name", "Kick", "color", "red"))),
				response -> {
					assertFalse(response.isError(), response.firstContent().asText().text());
					assertTrue(response.firstContent().asText().text().contains("\"Kick\""));
					assertTrue(response.firstContent().asText().text().contains("red (9)"));
				})
			.thenAssertResults();
	}

	@Test
	@DisplayName("a long read says how far it has got, when the client asks to be told")
	void reportsProgressWhileReadingTheDesk()
	{
		for (int channel = 1; channel <= 6; channel++)
		{
			console.replyWithText("/ch/" + channel + "/$name", "");
		}

		// The progress token is how a client says it wants to hear about it;
		// without one, nothing is sent.
		client.sendAndForget(client.newRequest("tools/call")
			.put("params", new JsonObject().put("name", "read_channels")
				.put("arguments", new JsonObject().put("from", 1).put("to", 6))
				.put("_meta", new JsonObject().put("progressToken", 1))));

		List<JsonObject> notifications = client.waitForNotifications(3).notifications();

		assertTrue(notifications.stream()
			.anyMatch(notification -> "notifications/progress".equals(notification.getString("method"))),
			notifications.toString());
	}

	@Test
	@DisplayName("a silent console is explained, not left as a hang")
	void explainsAConsoleThatDoesNotAnswer()
	{
		client.when().toolsCall("wing_get", Map.of("address", "/ch/1/nothing"), response -> {
			assertTrue(response.isError());
			assertTrue(response.firstContent().asText().text().contains("did not answer"));
		}).thenAssertResults();
	}
}
