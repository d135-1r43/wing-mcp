package net.herhoffer.wing.mcp.mutegroup;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The tag strings here are what the console actually wrote when channels were
 * assigned on the surface.
 */
class MuteGroupTagsTest
{
	@Test
	void readsASingleGroup()
	{
		assertEquals(Set.of(1), MuteGroupTags.groupsIn("#M1"));
	}

	@Test
	@DisplayName("several groups are comma-separated, exactly as the console writes them")
	void readsSeveralGroups()
	{
		assertEquals(Set.of(2, 3), MuteGroupTags.groupsIn("#M2,#M3"));
	}

	@Test
	void readsNothingFromAnEmptyField()
	{
		assertEquals(Set.of(), MuteGroupTags.groupsIn(""));
		assertEquals(Set.of(), MuteGroupTags.groupsIn(null));
		assertEquals(Set.of(), MuteGroupTags.groupsIn("   "));
	}

	@Test
	@DisplayName("the field is shared, so a tag that is not a mute group is not one")
	void ignoresOtherTags()
	{
		assertEquals(Set.of(1), MuteGroupTags.groupsIn("drums,#M1,wireless"));
		assertEquals(List.of("drums", "wireless"), MuteGroupTags.otherTags("drums,#M1,wireless"));
	}

	@Test
	@DisplayName("editing membership keeps somebody else's tags, in their order")
	void preservesOtherTagsWhenSettingGroups()
	{
		assertEquals("drums,wireless,#M2", MuteGroupTags.forGroups("drums,#M1,wireless", Set.of(2)));
	}

	@Test
	void writesSeveralGroupsInOrder()
	{
		assertEquals("#M1,#M3", MuteGroupTags.forGroups("", Set.of(3, 1)));
	}

	@Test
	void takingAChannelOutOfEveryGroupLeavesItsOtherTags()
	{
		assertEquals("drums", MuteGroupTags.forGroups("drums,#M1,#M2", Set.of()));
		assertEquals("", MuteGroupTags.forGroups("#M1", Set.of()));
	}

	@Test
	void roundTripsWhatTheConsoleWrote()
	{
		for (String tags : List.of("#M1", "#M2,#M3", "", "drums,#M4"))
		{
			assertEquals(tags, MuteGroupTags.forGroups(tags, MuteGroupTags.groupsIn(tags)), tags);
		}
	}

	@Test
	@DisplayName("a tag written twice is not written twice back")
	void doesNotDuplicate()
	{
		assertEquals("#M1", MuteGroupTags.forGroups("#M1,#M1", Set.of(1)));
	}
}
