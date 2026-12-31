package org.joinmastodon.android.ui.utils;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for optional bottom-bar placement of the composer's publish and
 * schedule actions, plus XML resource checks for the bottom action controls.
 */
public class ComposeActionPlacementTest{

	@Test
	public void defaultKeepsActionsInTopToolbar(){
		assertTrue(ComposeActionPlacement.showTopToolbarActions(false));
		assertFalse(ComposeActionPlacement.showBottomPublishButton(false));
		assertFalse(ComposeActionPlacement.showBottomScheduleButton(false, false));
		assertFalse(ComposeActionPlacement.showBottomScheduleButton(false, true));
	}

	@Test
	public void bottomOptionMovesActionsToBottomForNewPost(){
		assertFalse(ComposeActionPlacement.showTopToolbarActions(true));
		assertTrue(ComposeActionPlacement.showBottomPublishButton(true));
		assertTrue(ComposeActionPlacement.showBottomScheduleButton(true, false));
	}

	@Test
	public void bottomOptionHidesScheduleWhenEditing(){
		assertFalse(ComposeActionPlacement.showTopToolbarActions(true));
		assertTrue(ComposeActionPlacement.showBottomPublishButton(true));
		assertFalse(ComposeActionPlacement.showBottomScheduleButton(true, true));
	}

	@Test
	public void bottomOptionTightensSpacingToFitCompactScreens(){
		assertEquals(12, ComposeActionPlacement.toolStripStartMarginDp(false));
		assertEquals(12, ComposeActionPlacement.toolButtonGapDp(false));
		assertEquals(16, ComposeActionPlacement.charCounterEndMarginDp(false));

		assertEquals(8, ComposeActionPlacement.toolStripStartMarginDp(true));
		assertEquals(4, ComposeActionPlacement.toolButtonGapDp(true));
		assertEquals(8, ComposeActionPlacement.charCounterEndMarginDp(true));
	}

	@Test
	public void scheduleEnabledMirrorsPublishOrThreadExplanation(){
		assertFalse(ComposeActionPlacement.isScheduleEnabled(false, false));
		assertTrue(ComposeActionPlacement.isScheduleEnabled(true, false));
		assertTrue(ComposeActionPlacement.isScheduleEnabled(false, true));
		assertTrue(ComposeActionPlacement.isScheduleEnabled(true, true));
	}

	@Test
	public void composeLayoutDefinesBottomActionButtonsAndScrollableTools() throws IOException{
		String xml=readResource("src/main/res/layout/fragment_compose.xml");
		assertTrue(xml.contains("android:id=\"@+id/bottom_bar_tools_scroll\""));
		assertTrue(xml.contains("android:id=\"@+id/btn_schedule\""));
		assertTrue(xml.contains("android:id=\"@+id/btn_publish\""));
		assertTrue(xml.contains("android:contentDescription=\"@string/schedule\""));
		assertTrue(xml.contains("android:contentDescription=\"@string/publish\""));
	}

	private static String readResource(String relative) throws IOException{
		Path direct=Paths.get(relative);
		Path resolved=Files.exists(direct) ? direct : Paths.get("mastodon", relative);
		return new String(Files.readAllBytes(resolved), StandardCharsets.UTF_8);
	}
}
