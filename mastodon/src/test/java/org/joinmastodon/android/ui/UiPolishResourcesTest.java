package org.joinmastodon.android.ui;

import org.joinmastodon.android.ui.drawables.QuoteCardDrawable;
import org.joinmastodon.android.ui.viewholders.AccountViewHolder;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UiPolishResourcesTest{

	@Test
	public void accountViewHolderOnlyShowsVerifiedLinkWhenPresent(){
		assertFalse(AccountViewHolder.shouldShowVerifiedLink(null));
		assertFalse(AccountViewHolder.shouldShowVerifiedLink(""));
		assertTrue(AccountViewHolder.shouldShowVerifiedLink("howtolivebull.com"));
	}

	@Test
	public void linkCardsMatchQuoteCardRounding() throws Exception{
		String fgCard=readRes("src/main/res/drawable/fg_link_card.xml");
		String fgTopLink=readRes("src/main/res/drawable/fg_top_link_article_card.xml");
		String expected="android:radius=\""+QuoteCardDrawable.CORNER_RADIUS_DP+"dp\"";
		assertTrue(fgCard.contains(expected));
		assertTrue(fgTopLink.contains(expected));
	}

	@Test
	public void discoverSearchCopyAvoidsUpstreamMastodonBrandAndUsesInsetTabIndicator() throws Exception{
		String strings=readRes("src/main/res/values/strings.xml");
		assertFalse("Search hint should not hardcode Search Mastodon", strings.contains(">Search Mastodon<"));
		assertTrue(strings.contains("<string name=\"search_mastodon\">Search fediverse</string>"));

		String discover=readRes("src/main/res/layout/fragment_discover.xml");
		assertTrue(discover.contains("app:tabIndicator=\"@drawable/tab_indicator_m3_inset\""));
		assertTrue(discover.contains("app:tabIndicatorFullWidth=\"true\""));
	}

	@Test
	public void homeToolbarAndExpandPillFollowCalmerHierarchy() throws Exception{
		String homeToolbar=readRes("src/main/res/layout/home_toolbar.xml");
		assertTrue(homeToolbar.contains("android:textAppearance=\"@style/m3_body_small\""));
		assertTrue(homeToolbar.contains("android:textColor=\"?colorM3Outline\""));

		String textItem=readRes("src/main/res/layout/display_item_text.xml");
		assertTrue(textItem.contains("android:background=\"@drawable/bg_expand_pill\""));
		assertTrue(textItem.contains("android:textAllCaps=\"false\""));

		String inlineStatus=readRes("src/main/res/layout/display_item_inline_status.xml");
		assertTrue(inlineStatus.contains("android:id=\"@+id/inline_status_card\""));
	}

	private static String readRes(String moduleRelative) throws Exception{
		Path direct=Paths.get(moduleRelative);
		Path path=Files.exists(direct) ? direct : Paths.get("mastodon", moduleRelative);
		return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
	}
}
