package org.joinmastodon.android.fragments;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.api.session.AccountSessionManager.EmojiLoadState;
import org.joinmastodon.android.model.Emoji;
import org.joinmastodon.android.model.EmojiCategory;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

public class ComposeEmojiRefreshPolicyTest{

	@Test
	public void doesNotRefreshWhileUnloadedOrLoading(){
		assertFalse(ComposeFragment.shouldRefreshInstanceForEmptyEmojis(
				Collections.emptyList(), EmojiLoadState.UNLOADED, false));
		assertFalse(ComposeFragment.shouldRefreshInstanceForEmptyEmojis(
				Collections.emptyList(), EmojiLoadState.LOADING, false));
	}

	@Test
	public void doesNotRefreshWhenLoadedWithCachedEmojis(){
		Emoji e=new Emoji("blob", "https://example.social/blob.png", "https://example.social/blob.png");
		e.visibleInPicker=true;
		List<EmojiCategory> cached=List.of(new EmojiCategory("Cats", List.of(e)));
		assertFalse(ComposeFragment.shouldRefreshInstanceForEmptyEmojis(
				cached, EmojiLoadState.LOADED, false));
	}

	@Test
	public void refreshesOnceWhenLoadedWithNoCachedEmojis(){
		assertTrue(ComposeFragment.shouldRefreshInstanceForEmptyEmojis(
				Collections.emptyList(), EmojiLoadState.LOADED, false));
		assertTrue(ComposeFragment.shouldRefreshInstanceForEmptyEmojis(
				null, EmojiLoadState.LOADED, false));
		assertFalse(ComposeFragment.shouldRefreshInstanceForEmptyEmojis(
				Collections.emptyList(), EmojiLoadState.LOADED, true));
	}
}
