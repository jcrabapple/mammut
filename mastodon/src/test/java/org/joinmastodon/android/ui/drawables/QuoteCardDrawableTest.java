package org.joinmastodon.android.ui.drawables;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class QuoteCardDrawableTest{

	@Test
	public void computeFillColorProducesDistinctTonalSurfaceAcrossThemes(){
		// Mammut Dark
		int darkFill=QuoteCardDrawable.computeFillColor(0xFF151723, 0xFF3E404E, 0xFF71D6FE, true);
		int darkAlpha=(darkFill >>> 24) & 0xFF;
		assertEquals(0x61, darkAlpha);
		assertNotEquals(0xFF151723 & 0x00FFFFFF, darkFill & 0x00FFFFFF);

		// True Black raises alpha so dark surfaceVariant still reads above #000000
		int trueBlackFill=QuoteCardDrawable.computeFillColor(0xFF000000, 0xFF151723, 0xFF71D6FE, true);
		int trueBlackAlpha=(trueBlackFill >>> 24) & 0xFF;
		assertEquals(0xC8, trueBlackAlpha);
		assertTrue("True black fill should have stronger alpha than standard dark", trueBlackAlpha>darkAlpha);

		// Mammut Light
		int lightFill=QuoteCardDrawable.computeFillColor(0xFFEFE9F4, 0xFFDCD5E6, 0xFF05607B, false);
		int lightAlpha=(lightFill >>> 24) & 0xFF;
		assertEquals(0x73, lightAlpha);
	}

	@Test
	public void accentStrokeAndQuoteMarkColorsHaveExpectedAlphas(){
		int darkAccent=QuoteCardDrawable.computeAccentColor(0xFF71D6FE, true);
		int lightAccent=QuoteCardDrawable.computeAccentColor(0xFF05607B, false);
		assertEquals(0xBF, (darkAccent >>> 24) & 0xFF);
		assertEquals(0xB3, (lightAccent >>> 24) & 0xFF);

		int darkMark=QuoteCardDrawable.computeQuoteMarkColor(0xFF71D6FE, true);
		int lightMark=QuoteCardDrawable.computeQuoteMarkColor(0xFF05607B, false);
		assertEquals(0x38, (darkMark >>> 24) & 0xFF);
		assertEquals(0x30, (lightMark >>> 24) & 0xFF);
		assertTrue("Quote mark should remain subtler than the accent rail", ((darkMark >>> 24) & 0xFF)<((darkAccent >>> 24) & 0xFF));

		int darkStroke=QuoteCardDrawable.computeStrokeColor(0xFF3E404E, 0xFFA5A8B9, true);
		int lightStroke=QuoteCardDrawable.computeStrokeColor(0xFFC3C6D7, 0xFF6C6F7E, false);
		assertEquals(0xB8, (darkStroke >>> 24) & 0xFF);
		assertEquals(0xCC, (lightStroke >>> 24) & 0xFF);
	}

	@Test
	public void helperColorMathHandlesBoundaries(){
		assertTrue(QuoteCardDrawable.isNearBlack(0xFF000000));
		assertTrue(QuoteCardDrawable.isNearBlack(0xFF080808));
		assertFalse(QuoteCardDrawable.isNearBlack(0xFF151723));
		assertFalse(QuoteCardDrawable.isNearBlack(0xFFFFFFFF));

		assertEquals(0xFF000000, QuoteCardDrawable.mixRgb(0xFF000000, 0xFFFFFFFF, -0.5f));
		assertEquals(0xFFFFFFFF, QuoteCardDrawable.mixRgb(0xFF000000, 0xFFFFFFFF, 1.5f));
		assertEquals(0xFF808080, QuoteCardDrawable.mixRgb(0xFF000000, 0xFFFFFFFF, 0.5f));

		assertEquals(0x00123456, QuoteCardDrawable.withAlpha(0xFF123456, -10));
		assertEquals(0xFF123456, QuoteCardDrawable.withAlpha(0x00123456, 300));
	}

	@Test
	public void quoteSelectorDrawableMatchesCardCornerRadius() throws Exception{
		Path selectorPath=resolveRepoPath("src/main/res/drawable/bg_quote_card_selector.xml");
		String xml=new String(Files.readAllBytes(selectorPath), StandardCharsets.UTF_8);
		assertTrue(
				"Quote selector mask should match QuoteCardDrawable corner radius",
				xml.contains("android:radius=\""+QuoteCardDrawable.CORNER_RADIUS_DP+"dp\"")
		);
	}

	private static Path resolveRepoPath(String moduleRelative){
		Path direct=Paths.get(moduleRelative);
		if(Files.exists(direct))
			return direct;
		return Paths.get("mastodon", moduleRelative);
	}
}
