package org.joinmastodon.android.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SwitchableSelectorDrawableTest{

	@Test
	public void isPressedStateMatchesOnlyWhenStatePressedIsPresent(){
		assertFalse(SwitchableSelectorDrawable.isPressedState(null));
		assertFalse(SwitchableSelectorDrawable.isPressedState(new int[0]));
		assertFalse(SwitchableSelectorDrawable.isPressedState(new int[]{android.R.attr.state_enabled}));
		assertFalse(SwitchableSelectorDrawable.isPressedState(new int[]{android.R.attr.state_enabled, android.R.attr.state_focused}));
		assertTrue(SwitchableSelectorDrawable.isPressedState(new int[]{android.R.attr.state_pressed}));
		assertTrue(SwitchableSelectorDrawable.isPressedState(new int[]{android.R.attr.state_enabled, android.R.attr.state_pressed}));
	}

	@Test
	public void notificationsMenuKeepsSecondaryActionsInOverflowAndOmitsRedundantUnreadChip() throws Exception{
		Path menuPath=resolveRepoPath("src/main/res/menu/notifications.xml");
		String menuXml=new String(Files.readAllBytes(menuPath), StandardCharsets.UTF_8);

		assertTrue(menuXml.contains("android:id=\"@+id/mark_all_read\""));
		assertTrue(menuXml.contains("android:id=\"@+id/filters\""));
		assertTrue(menuXml.contains("android:id=\"@+id/clear_notifications\""));
		assertFalse("Notifications menu should not force every item as always", menuXml.contains("android:showAsAction=\"always\""));
		assertTrue("Filters should live in the overflow menu", menuXml.matches("(?s).*@\\+id/filters.*?android:showAsAction=\"never\".*"));
		assertTrue("Clear all should live in the overflow menu", menuXml.matches("(?s).*@\\+id/clear_notifications.*?android:showAsAction=\"never\".*"));

		Path fragPath=resolveRepoPath("src/main/java/org/joinmastodon/android/fragments/NotificationsListFragment.java");
		String fragJava=new String(Files.readAllBytes(fragPath), StandardCharsets.UTF_8);
		assertFalse("Notifications toolbar should not add a redundant unread bell chip", fragJava.contains("NavToolbarUtils.addUnreadChip("));
	}

	private static Path resolveRepoPath(String moduleRelative){
		Path direct=Paths.get(moduleRelative);
		if(Files.exists(direct))
			return direct;
		return Paths.get("mastodon", moduleRelative);
	}
}
