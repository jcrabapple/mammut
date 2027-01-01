package org.joinmastodon.android.ui.utils;

import android.os.Build;
import android.view.View;
import android.view.WindowInsetsController;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SystemUiCompatTest{

	@Test
	public void selectsInsetsControllerStartingAtApi30(){
		assertFalse(SystemUiCompat.useInsetsController(Build.VERSION_CODES.M));
		assertFalse(SystemUiCompat.useInsetsController(Build.VERSION_CODES.N));
		assertFalse(SystemUiCompat.useInsetsController(Build.VERSION_CODES.P));
		assertFalse(SystemUiCompat.useInsetsController(Build.VERSION_CODES.Q));
		assertTrue(SystemUiCompat.useInsetsController(Build.VERSION_CODES.R));
		assertTrue(SystemUiCompat.useInsetsController(Build.VERSION_CODES.S));
		assertTrue(SystemUiCompat.useInsetsController(35));
		assertTrue(SystemUiCompat.useInsetsController(36));
	}

	@Test
	public void selectsWindowInsetsTypeApiStartingAtApi30(){
		assertFalse(SystemUiCompat.useWindowInsetsTypeApi(Build.VERSION_CODES.M));
		assertFalse(SystemUiCompat.useWindowInsetsTypeApi(Build.VERSION_CODES.O_MR1));
		assertFalse(SystemUiCompat.useWindowInsetsTypeApi(Build.VERSION_CODES.P));
		assertFalse(SystemUiCompat.useWindowInsetsTypeApi(Build.VERSION_CODES.Q));
		assertTrue(SystemUiCompat.useWindowInsetsTypeApi(Build.VERSION_CODES.R));
		assertTrue(SystemUiCompat.useWindowInsetsTypeApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE));
		assertTrue(SystemUiCompat.useWindowInsetsTypeApi(36));
	}

	@Test
	public void supportsTappableElementInsetsStartingAtApi29(){
		assertFalse(SystemUiCompat.supportsTappableElementInsets(Build.VERSION_CODES.M));
		assertFalse(SystemUiCompat.supportsTappableElementInsets(Build.VERSION_CODES.O_MR1));
		assertFalse(SystemUiCompat.supportsTappableElementInsets(Build.VERSION_CODES.P));
		assertTrue(SystemUiCompat.supportsTappableElementInsets(Build.VERSION_CODES.Q));
		assertTrue(SystemUiCompat.supportsTappableElementInsets(Build.VERSION_CODES.R));
		assertTrue(SystemUiCompat.supportsTappableElementInsets(36));
	}

	@Test
	public void gestureNavigationDetectionMatchesTappableBottomZero(){
		assertTrue(SystemUiCompat.isGestureNavigationFromTappableBottom(0));
		assertFalse(SystemUiCompat.isGestureNavigationFromTappableBottom(1));
		assertFalse(SystemUiCompat.isGestureNavigationFromTappableBottom(126));
	}

	@Test
	public void computeGestureNavigationBottomInsetHonorsApiLevelAndNavigationMode(){
		assertEquals(0, SystemUiCompat.computeGestureNavigationBottomInset(Build.VERSION_CODES.M, 0, 72));
		assertEquals(0, SystemUiCompat.computeGestureNavigationBottomInset(Build.VERSION_CODES.P, 0, 72));
		assertEquals(72, SystemUiCompat.computeGestureNavigationBottomInset(Build.VERSION_CODES.Q, 0, 72));
		assertEquals(0, SystemUiCompat.computeGestureNavigationBottomInset(Build.VERSION_CODES.Q, 126, 126));
		assertEquals(64, SystemUiCompat.computeGestureNavigationBottomInset(Build.VERSION_CODES.R, 0, 64));
		assertEquals(0, SystemUiCompat.computeGestureNavigationBottomInset(Build.VERSION_CODES.R, 126, 126));
		assertEquals(0, SystemUiCompat.computeGestureNavigationBottomInset(36, 0, 0));
	}

	@Test
	public void edgeInsetsValueSemantics(){
		SystemUiCompat.EdgeInsets a=new SystemUiCompat.EdgeInsets(1, 2, 3, 4);
		SystemUiCompat.EdgeInsets b=new SystemUiCompat.EdgeInsets(1, 2, 3, 4);
		SystemUiCompat.EdgeInsets c=new SystemUiCompat.EdgeInsets(1, 2, 3, 5);
		assertEquals(a, b);
		assertEquals(a.hashCode(), b.hashCode());
		assertNotEquals(a, c);
		assertNotEquals(a, null);
		assertEquals(new SystemUiCompat.EdgeInsets(0, 0, 0, 0), SystemUiCompat.EdgeInsets.NONE);
		assertEquals("EdgeInsets{left=1, top=2, right=3, bottom=4}", a.toString());
	}

	@Test
	public void nullInputsAreSafelyIgnored(){
		SystemUiCompat.configureEdgeToEdgeOverlay(null, null);
		SystemUiCompat.setImmersiveSystemBars(null, true);
		SystemUiCompat.setImmersiveSystemBars(null, false);
		SystemUiCompat.copyLightSystemBarAppearance(null, null);
		SystemUiCompat.configureDarkEdgeToEdgeDialog(null);
		SystemUiCompat.clearLightNavigationBar(null);
		SystemUiCompat.configureThemeTransitionOverlay(null, null, null);
		assertEquals(SystemUiCompat.EdgeInsets.NONE, SystemUiCompat.getSystemBarInsets(null));
		assertEquals(0, SystemUiCompat.getSystemBarInsetTop(null));
		assertEquals(0, SystemUiCompat.getSystemBarInsetBottom(null));
		assertEquals(SystemUiCompat.EdgeInsets.NONE, SystemUiCompat.getTappableElementInsets(null));
		assertFalse(SystemUiCompat.isGestureNavigation(null));
		assertEquals(0, SystemUiCompat.getGestureNavigationBottomInset(null));
		assertEquals(SystemUiCompat.EdgeInsets.NONE, SystemUiCompat.getStableSystemBarInsets(null));
		assertNull(SystemUiCompat.replaceSystemBarInsets(null, 1, 2, 3, 4));
		assertNull(SystemUiCompat.consumeSystemBarInsets(null));
		assertNull(SystemUiCompat.consumeStableSystemBarInsets(null));
	}

	@Test
	public void extractsOnlyLightSystemBarAppearanceBits(){
		int both=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
				| WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
		assertEquals(0, SystemUiCompat.extractLightSystemBarsAppearance(0));
		assertEquals(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
				SystemUiCompat.extractLightSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS));
		assertEquals(WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
				SystemUiCompat.extractLightSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS));
		assertEquals(both, SystemUiCompat.extractLightSystemBarsAppearance(both | 0x100));
	}

	@Test
	@SuppressWarnings("deprecation")
	public void legacyEdgeToEdgeOverlayFlagsMatchExpectedBits(){
		int expected=View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
				| View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
				| View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
		assertEquals(expected, SystemUiCompat.computeLegacyEdgeToEdgeOverlayFlags());
	}

	@Test
	@SuppressWarnings("deprecation")
	public void legacyImmersiveFlagsToggleWithoutClobberingLayoutFlags(){
		int layoutFlags=SystemUiCompat.computeLegacyEdgeToEdgeOverlayFlags();
		int hidden=SystemUiCompat.computeLegacyImmersiveFlags(layoutFlags, true);
		assertEquals(
				layoutFlags
						| View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
						| View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
						| View.SYSTEM_UI_FLAG_FULLSCREEN,
				hidden
		);

		int shown=SystemUiCompat.computeLegacyImmersiveFlags(hidden, false);
		assertEquals(layoutFlags, shown);
	}

	@Test
	@SuppressWarnings("deprecation")
	public void legacyCopyLightFlagsCopiesOnlyLightBarBits(){
		int baseTarget=SystemUiCompat.computeLegacyEdgeToEdgeOverlayFlags();
		int source=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
				| View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
				| View.SYSTEM_UI_FLAG_FULLSCREEN;
		assertEquals(
				baseTarget | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR,
				SystemUiCompat.computeLegacyCopiedLightFlags(baseTarget, source)
		);
	}

	@Test
	@SuppressWarnings("deprecation")
	public void legacyDarkDialogFlagsEnableEdgeToEdgeAndClearLightBars(){
		int initial=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
		int result=SystemUiCompat.computeLegacyDarkDialogFlags(initial);
		assertEquals(
				View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
						| View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
						| View.SYSTEM_UI_FLAG_LAYOUT_STABLE,
				result
		);
	}

	@Test
	@SuppressWarnings("deprecation")
	public void legacyClearLightNavigationBarPreservesStatusBarFlag(){
		int initial=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
		assertEquals(
				View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR,
				SystemUiCompat.computeLegacyClearLightNavigationBarFlags(initial)
		);
	}

	@Test
	@SuppressWarnings("deprecation")
	public void legacyThemeTransitionFlagsCombineLayoutAndSourceLightBars(){
		int source=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
		assertEquals(
				View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
						| View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
						| View.SYSTEM_UI_FLAG_LAYOUT_STABLE
						| View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR,
				SystemUiCompat.computeLegacyThemeTransitionFlags(source)
		);
	}
}
