package org.joinmastodon.android.fragments.settings;

import org.joinmastodon.android.GlobalUserPreferences;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SettingsTranslationStateTest{
	@Test
	public void translateOpenedIsDisabledWhenServiceIsOff(){
		assertFalse(SettingsTranslationFragment.isTranslateOpenedEnabled(GlobalUserPreferences.TranslationService.OFF));
	}

	@Test
	public void translateOpenedIsDisabledWhenServiceIsNull(){
		assertFalse(SettingsTranslationFragment.isTranslateOpenedEnabled(null));
	}

	@Test
	public void translateOpenedIsEnabledWhenServiceIsMammut(){
		assertTrue(SettingsTranslationFragment.isTranslateOpenedEnabled(GlobalUserPreferences.TranslationService.MAMMUT));
	}

	@Test
	public void translateOpenedIsEnabledWhenServiceIsCustom(){
		assertTrue(SettingsTranslationFragment.isTranslateOpenedEnabled(GlobalUserPreferences.TranslationService.CUSTOM));
	}
}
