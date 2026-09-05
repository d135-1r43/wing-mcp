/**
 * Band templates: an input list saved on this machine and put back on the desk
 * on demand.
 * <p>
 * They live here rather than on the console because the remote protocol can
 * only <em>recall</em> scenes, never create or save them (spec C4). A template
 * is therefore a JSON file — readable, editable by hand, and keepable in
 * version control next to the code.
 * <p>
 * A leaf package: plain data and file I/O, with no knowledge of OSC, of the
 * transport, or of the MCP tools that orchestrate it.
 */
package net.herhoffer.wing.template;
