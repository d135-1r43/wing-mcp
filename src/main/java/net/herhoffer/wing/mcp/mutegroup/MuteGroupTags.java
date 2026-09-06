package net.herhoffer.wing.mcp.mutegroup;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A channel's tag string, which is where mute group membership lives.
 * <p>
 * The field is shared: {@code #M1} marks mute group 1, and anything else in
 * there is somebody's own tag for grouping and filtering. So membership is
 * edited by replacing only the {@code #Mn} entries and leaving every other tag
 * exactly where it was.
 */
final class MuteGroupTags
{
	private static final Pattern MUTE_GROUP = Pattern.compile("#M(\\d+)");

	private static final String SEPARATOR = ",";

	private MuteGroupTags()
	{
	}

	/** Which mute groups this tag string puts a channel in. */
	static Set<Integer> groupsIn(String tags)
	{
		Set<Integer> groups = new TreeSet<>();
		for (String tag : split(tags))
		{
			Matcher matcher = MUTE_GROUP.matcher(tag);
			if (matcher.matches())
			{
				groups.add(Integer.valueOf(matcher.group(1)));
			}
		}
		return groups;
	}

	/**
	 * Everything in the tag string that is not a mute group, in the order it
	 * was written.
	 */
	static List<String> otherTags(String tags)
	{
		return split(tags).stream().filter(tag -> !MUTE_GROUP.matcher(tag).matches()).toList();
	}

	/**
	 * The tag string a channel should carry to be in exactly these mute groups,
	 * keeping its other tags.
	 */
	static String forGroups(String tags, Set<Integer> groups)
	{
		List<String> written = new ArrayList<>(otherTags(tags));
		new TreeSet<>(groups).forEach(group -> written.add("#M" + group));
		return String.join(SEPARATOR, written);
	}

	private static List<String> split(String tags)
	{
		if (tags == null || tags.isBlank())
		{
			return List.of();
		}
		Set<String> unique = new LinkedHashSet<>();
		for (String tag : tags.split(SEPARATOR))
		{
			if (!tag.isBlank())
			{
				unique.add(tag.trim());
			}
		}
		return List.copyOf(unique);
	}
}
