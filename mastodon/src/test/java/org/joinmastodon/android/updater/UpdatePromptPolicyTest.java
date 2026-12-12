package org.joinmastodon.android.updater;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UpdatePromptPolicyTest{

	@Test
	public void autoPromptsOnceForNewAvailableOrDownloadedRelease(){
		assertTrue(UpdatePromptPolicy.shouldAutoPrompt(GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE, "1.6.10", null, null));
		assertTrue(UpdatePromptPolicy.shouldAutoPrompt(GithubSelfUpdater.UpdateState.DOWNLOADED, "1.6.10", null, null));
		assertTrue(UpdatePromptPolicy.shouldAutoPrompt(GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE, "1.6.11", "1.6.10", "1.6.10"));

		// Suppress when already dismissed or already prompted this session
		assertFalse(UpdatePromptPolicy.shouldAutoPrompt(GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE, "1.6.10", "1.6.10", null));
		assertFalse(UpdatePromptPolicy.shouldAutoPrompt(GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE, "1.6.10", null, "1.6.10"));

		// Never auto-prompt while checking, downloading, or with no update
		assertFalse(UpdatePromptPolicy.shouldAutoPrompt(GithubSelfUpdater.UpdateState.NO_UPDATE, "1.6.10", null, null));
		assertFalse(UpdatePromptPolicy.shouldAutoPrompt(GithubSelfUpdater.UpdateState.CHECKING, "1.6.10", null, null));
		assertFalse(UpdatePromptPolicy.shouldAutoPrompt(GithubSelfUpdater.UpdateState.DOWNLOADING, "1.6.10", null, null));
		assertFalse(UpdatePromptPolicy.shouldAutoPrompt(GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE, "", null, null));
	}

	@Test
	public void notificationPostsAtMostOncePerNonDismissedVersion(){
		assertTrue(UpdatePromptPolicy.shouldPostNotification(GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE, "1.6.10", null, null));
		assertTrue(UpdatePromptPolicy.shouldPostNotification(GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE, "1.6.11", "1.6.10", "1.6.10"));

		assertFalse(UpdatePromptPolicy.shouldPostNotification(GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE, "1.6.10", "1.6.10", null));
		assertFalse(UpdatePromptPolicy.shouldPostNotification(GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE, "1.6.10", null, "1.6.10"));
		assertFalse(UpdatePromptPolicy.shouldPostNotification(GithubSelfUpdater.UpdateState.DOWNLOADING, "1.6.10", null, null));
	}

	@Test
	public void actionableUpdateMatchesBadgeStates(){
		assertFalse(UpdatePromptPolicy.hasActionableUpdate(null));
		assertFalse(UpdatePromptPolicy.hasActionableUpdate(GithubSelfUpdater.UpdateState.NO_UPDATE));
		assertFalse(UpdatePromptPolicy.hasActionableUpdate(GithubSelfUpdater.UpdateState.CHECKING));
		assertTrue(UpdatePromptPolicy.hasActionableUpdate(GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE));
		assertTrue(UpdatePromptPolicy.hasActionableUpdate(GithubSelfUpdater.UpdateState.DOWNLOADING));
		assertTrue(UpdatePromptPolicy.hasActionableUpdate(GithubSelfUpdater.UpdateState.DOWNLOADED));
	}

	@Test
	public void formatsGithubReleaseNotesMarkdownCleanly(){
		String raw="## What's Changed\r\n"
				+"- Fix the **favorites star** icon in `ExtendedFooter`.\r\n"
				+"* Add [in-app updates](https://github.com/jcrabapple/mammut/releases).\r\n"
				+"\r\n"
				+"**Full Changelog**: https://github.com/jcrabapple/mammut/compare/v1.6.9...v1.6.10\r\n";

		String formatted=UpdatePromptPolicy.formatReleaseNotes(raw);
		assertEquals(
				"What's Changed\n• Fix the favorites star icon in ExtendedFooter.\n• Add in-app updates.",
				formatted);
		assertEquals("", UpdatePromptPolicy.formatReleaseNotes("   \n  "));
		assertEquals("", UpdatePromptPolicy.formatReleaseNotes(null));
	}
}
