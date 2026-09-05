package net.herhoffer.wing;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Guards the layering: the protocol layer stays free of the framework and of
 * the MCP surface, so it can be unit-tested with plain {@code new} and swapped
 * behind a different transport later.
 * <p>
 * Dependencies point one way only:
 *
 * <pre>
 * mcp (tools, resources)  →  transport (WingClient)  →  osc (codec)
 * </pre>
 */
class ArchitectureTest
{
	private static final JavaClasses PRODUCTION_CLASSES = new ClassFileImporter()
		.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("net.herhoffer.wing");

	@Test
	@DisplayName("the osc package knows nothing about Quarkus, CDI or Jackson")
	void oscLayerIsFrameworkFree()
	{
		ArchRule rule = noClasses().that().resideInAPackage("..osc..").should().dependOnClassesThat()
			.resideInAnyPackage("io.quarkus..", "io.quarkiverse..", "jakarta..", "com.fasterxml..", "org.jboss..")
			.because("the OSC codec must stay plain Java: testable without a container, reusable off Quarkus");

		rule.check(PRODUCTION_CLASSES);
	}

	@Test
	@DisplayName("the osc package knows nothing about the MCP surface or the transport")
	void oscLayerDoesNotDependOnOuterLayers()
	{
		ArchRule rule = noClasses().that().resideInAPackage("..osc..").should().dependOnClassesThat()
			.resideInAnyPackage("..mcp..", "..transport..")
			.because("dependencies point inward; the wire format must not know who is asking");

		rule.check(PRODUCTION_CLASSES);
	}

	@Test
	@DisplayName("the osc package does no networking")
	void oscLayerDoesNotTouchSockets()
	{
		ArchRule rule = noClasses().that().resideInAPackage("..osc..").should().dependOnClassesThat()
			.resideInAnyPackage("java.net..", "java.nio.channels..")
			.because("encoding bytes and moving bytes are separate concerns; the transport owns the socket");

		rule.check(PRODUCTION_CLASSES);
	}

	@Test
	@DisplayName("the transport layer knows nothing about the MCP surface")
	void transportLayerDoesNotDependOnOuterLayers()
	{
		ArchRule rule = noClasses().that().resideInAPackage("..transport..").should().dependOnClassesThat()
			.resideInAPackage("..mcp..")
			.because("the transport serves whoever calls it; it must not know it is serving MCP tools");

		rule.check(PRODUCTION_CLASSES);
	}

	@Test
	@DisplayName("templates are a leaf: plain data and files, nothing about the console")
	void templateLayerDependsOnNothingOfOurs()
	{
		ArchRule rule = noClasses().that().resideInAPackage("..template..").should().dependOnClassesThat()
			.resideInAnyPackage("..osc..", "..transport..", "..mcp..")
			.because("a saved input list is data; it must not know how the console is spoken to");

		rule.check(PRODUCTION_CLASSES);
	}

	@Test
	@DisplayName("the MCP layer never speaks OSC directly")
	void mcpLayerGoesThroughTheTransport()
	{
		ArchRule rule = noClasses().that().resideInAPackage("..mcp..").should().dependOnClassesThat()
			.resideInAPackage("..osc..")
			.because("tools express intent against WingClient; only the transport encodes and decodes OSC")
			// The mcp package does not exist yet; the rule is here to fail the
			// day it is added wrongly.
			.allowEmptyShould(true);

		rule.check(PRODUCTION_CLASSES);
	}
}
