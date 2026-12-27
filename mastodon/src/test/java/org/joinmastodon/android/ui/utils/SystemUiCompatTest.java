package org.joinmastodon.android.ui.utils;

import android.os.Build;
import android.view.View;
import android.view.WindowInsetsController;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
