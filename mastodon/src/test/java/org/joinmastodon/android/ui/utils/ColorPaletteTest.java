package org.joinmastodon.android.ui.utils;

import org.joinmastodon.android.api.session.AccountLocalPreferences;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

public class ColorPaletteTest{

	@Test
	public void blackDoesNotOverwriteDark(){
		ColorPalette palette=new ColorPalette(1)
				.dark(2, 3)
				.black(4, 5);

		assertEquals(1, palette.getBase());
		assertEquals(2, palette.getDark());
		assertEquals(3, palette.getAutoDark());
		assertEquals(4, palette.getBlack());
		assertEquals(5, palette.getAutoBlack());
	}

	@Test
	public void nordRegistersDistinctDarkAndTrueBlackOverlays(){
		ColorPalette nord=ColorPalette.palettes.get(AccountLocalPreferences.ColorPreference.NORD);
		assertNotNull(nord);
		assertNotEquals(0, nord.getBase());
		assertNotEquals(0, nord.getDark());
		assertNotEquals(0, nord.getAutoDark());
		assertNotEquals(0, nord.getBlack());
		assertNotEquals(0, nord.getAutoBlack());
		assertNotEquals(nord.getDark(), nord.getBlack());
		assertNotEquals(nord.getAutoDark(), nord.getAutoBlack());
		assertNotEquals(nord.getDark(), nord.getAutoDark());
		assertNotEquals(nord.getBlack(), nord.getAutoBlack());
	}
}
