package org.joinmastodon.android.ui;

import android.view.Gravity;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SnackbarCompactLayoutTest{

	@Test
	public void rightSideFabAnchorsCompactSnackbarAtStart(){
		float density=3f;
		int screenWidthPx=Math.round(412*density);
		Snackbar.CompactLayout layout=Snackbar.CompactLayout.compute(false, screenWidthPx, 0, density);

		assertEquals(Gravity.BOTTOM | Gravity.START, layout.gravity);
		assertEquals(Math.round(Snackbar.CompactLayout.MAX_COMPACT_WIDTH_DP*density), layout.maxWidthPx);
		int snackbarRightEdgePx=Math.round(Snackbar.CompactLayout.OUTER_MARGIN_DP*density)+layout.maxWidthPx;
		int fabLeftEdgePx=screenWidthPx-Math.round((Snackbar.CompactLayout.OUTER_MARGIN_DP+Snackbar.CompactLayout.FAB_SIZE_DP)*density);
		assertTrue("Compact snackbar must stay well clear of the right-side FAB", snackbarRightEdgePx<fabLeftEdgePx);
	}

	@Test
	public void leftSideFabAnchorsCompactSnackbarAtEnd(){
		float density=3f;
		int screenWidthPx=Math.round(412*density);
		Snackbar.CompactLayout layout=Snackbar.CompactLayout.compute(true, screenWidthPx, 0, density);

		assertEquals(Gravity.BOTTOM | Gravity.END, layout.gravity);
		assertEquals(Math.round(Snackbar.CompactLayout.MAX_COMPACT_WIDTH_DP*density), layout.maxWidthPx);
		int fabRightEdgePx=Math.round((Snackbar.CompactLayout.OUTER_MARGIN_DP+Snackbar.CompactLayout.FAB_SIZE_DP)*density);
		int snackbarLeftEdgePx=screenWidthPx-Math.round(Snackbar.CompactLayout.OUTER_MARGIN_DP*density)-layout.maxWidthPx;
		assertTrue("Compact snackbar must stay well clear of the left-side FAB", snackbarLeftEdgePx>fabRightEdgePx);
	}

	@Test
	public void narrowScreenClampsMaxWidthToPreserveFabReserve(){
		float density=2f;
		int screenWidthPx=Math.round(320*density);
		Snackbar.CompactLayout layout=Snackbar.CompactLayout.compute(false, screenWidthPx, 0, density);

		int expectedMaxWidthPx=Math.round((320-Snackbar.CompactLayout.OUTER_MARGIN_DP-Snackbar.CompactLayout.FAB_RESERVE_DP)*density);
		assertEquals(expectedMaxWidthPx, layout.maxWidthPx);
		assertTrue(layout.maxWidthPx>0);
	}

	@Test
	public void bottomOffsetMatchesFabInsetFloorAndCentering(){
		float density=3f;
		int screenWidthPx=Math.round(412*density);

		Snackbar.CompactLayout noInset=Snackbar.CompactLayout.compute(false, screenWidthPx, 0, density);
		assertEquals(Math.round(Snackbar.CompactLayout.FAB_VERTICAL_CENTER_OFFSET_DP*density), noInset.bottomOffsetPx);

		int smallGestureInset=Math.round(16*density);
		Snackbar.CompactLayout gestureInset=Snackbar.CompactLayout.compute(false, screenWidthPx, smallGestureInset, density);
		assertEquals(Math.round((Snackbar.CompactLayout.MIN_INSET_FLOOR_DP+Snackbar.CompactLayout.FAB_VERTICAL_CENTER_OFFSET_DP)*density), gestureInset.bottomOffsetPx);

		int threeButtonInset=Math.round(48*density);
		Snackbar.CompactLayout navBarInset=Snackbar.CompactLayout.compute(false, screenWidthPx, threeButtonInset, density);
		assertEquals(threeButtonInset+Math.round(Snackbar.CompactLayout.FAB_VERTICAL_CENTER_OFFSET_DP*density), navBarInset.bottomOffsetPx);
	}
}
