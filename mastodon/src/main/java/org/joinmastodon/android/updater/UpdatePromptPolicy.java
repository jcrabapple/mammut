package org.joinmastodon.android.updater;

import androidx.annotation.Nullable;

/**
 * Pure JVM policy helpers for Mammut's GitHub self-updater:
 * - Deciding when to proactively prompt or notify the user about a release
 * - Formatting GitHub release markdown into clean, readable plain text for the in-app dialog
 */
public final class UpdatePromptPolicy{
	private UpdatePromptPolicy(){}

	/**
	 * Returns true if the app should automatically show the update prompt dialog for
	 * {@code version} during the current session.
	 */
	public static boolean shouldAutoPrompt(
			@Nullable GithubSelfUpdater.UpdateState state,
			@Nullable String version,
			@Nullable String dismissedVersion,
			@Nullable String alreadyPromptedVersion){
		if(state!=GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE && state!=GithubSelfUpdater.UpdateState.DOWNLOADED)
			return false;
		if(version==null || version.trim().isEmpty())
			return false;
		if(version.equals(dismissedVersion))
			return false;
		if(version.equals(alreadyPromptedVersion))
			return false;
		return true;
	}

	/**
	 * Returns true if an update is currently available, downloading, or ready to install
	 * (used to show the Nav Menu Settings badge and Settings update banner).
	 */
	public static boolean hasActionableUpdate(@Nullable GithubSelfUpdater.UpdateState state){
		return state==GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE
				|| state==GithubSelfUpdater.UpdateState.DOWNLOADING
				|| state==GithubSelfUpdater.UpdateState.DOWNLOADED;
	}

	/**
	 * Returns true if a local Android notification should be posted for {@code version}
	 * (posted at most once per discovered version).
	 */
	public static boolean shouldPostNotification(
			@Nullable GithubSelfUpdater.UpdateState state,
			@Nullable String version,
			@Nullable String lastNotifiedVersion,
			@Nullable String dismissedVersion){
		if(state!=GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE && state!=GithubSelfUpdater.UpdateState.DOWNLOADED)
			return false;
		if(version==null || version.trim().isEmpty())
			return false;
		if(version.equals(lastNotifiedVersion) || version.equals(dismissedVersion))
			return false;
		return true;
	}

	/**
	 * Formats GitHub release markdown body into clean, compact plain text for an Android dialog:
	 * - Strips the auto-generated "**Full Changelog**: ..." footer line
	 * - Strips markdown heading markers ("## What's Changed" -> "What's Changed")
	 * - Converts leading "- " / "* " list markers into "• "
	 * - Strips bold "**text**" / inline code "`text`" markers
	 * - Collapses excessive blank lines
	 */
	public static String formatReleaseNotes(@Nullable String rawMarkdown){
		if(rawMarkdown==null || rawMarkdown.trim().isEmpty())
			return "";
		String[] lines=rawMarkdown.replace("\r\n", "\n").replace('\r', '\n').split("\n");
		StringBuilder out=new StringBuilder();
		boolean prevBlank=true;
		for(String rawLine:lines){
			String line=rawLine.trim();
			if(line.isEmpty()){
				if(!prevBlank && out.length()>0){
					out.append('\n');
					prevBlank=true;
				}
				continue;
			}
			String lower=line.toLowerCase(java.util.Locale.US);
			if(lower.startsWith("**full changelog**") || lower.startsWith("full changelog:")){
				continue;
			}
			// Strip leading markdown headings (e.g. "## What's Changed")
			if(line.startsWith("#")){
				line=line.replaceFirst("^#+\\s*", "");
			}else if(line.startsWith("- ") || line.startsWith("* ")){
				line="• "+line.substring(2).trim();
			}
			// Clean simple inline markdown formatting
			line=line.replace("**", "").replace("`", "");
			// Convert markdown links [label](url) -> label
			line=line.replaceAll("\\[([^\\]]+)\\]\\([^)]+\\)", "$1");
			if(line.isEmpty())
				continue;
			if(out.length()>0 && !prevBlank)
				out.append('\n');
			else if(out.length()>0 && prevBlank)
				out.append('\n');
			out.append(line);
			prevBlank=false;
		}
		return out.toString().trim();
	}
}
