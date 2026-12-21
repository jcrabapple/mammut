package org.joinmastodon.android.ui.views;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Ensures the navigation FAB background, ripple, and glyph tints bind to theme
 * attributes so the FAB follows light/dark mode and every color palette.
 */
public class NavFabThemeResourcesTest{
	private static String readRes(String relativePath) throws IOException{
		String[] candidates={
				"src/main/res/"+relativePath,
				"mastodon/src/main/res/"+relativePath,
				"../mastodon/src/main/res/"+relativePath,
		};
		for(String candidate : candidates){
			Path p=Paths.get(System.getProperty("user.dir", ".")).resolve(candidate);
			if(Files.exists(p))
				return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
		}
		throw new IOException("could not locate res/"+relativePath+" from user.dir="+System.getProperty("user.dir"));
	}

	@Test
	public void navFabBackgroundUsesThemePrimaryColor() throws IOException{
		String xml=readRes("drawable/bg_nav_fab.xml");
		assertTrue("FAB background must use theme ?colorM3Primary",
				xml.contains("android:color=\"?colorM3Primary\""));
		assertTrue("FAB ripple must use theme-aware @color/m3_on_primary_overlay",
				xml.contains("android:color=\"@color/m3_on_primary_overlay\""));
		assertFalse("FAB background must not hardcode mammut_brand_fab",
				xml.contains("mammut_brand_fab"));
	}

	@Test
	public void navFabGlyphsUseThemeOnPrimaryTint() throws IOException{
		String xml=readRes("layout/nav_menu.xml");
		int linesIdx=xml.indexOf("@+id/fab_glyph_lines");
		int closeIdx=xml.indexOf("@+id/fab_glyph_close");
		assertTrue("fab_glyph_lines present", linesIdx>=0);
		assertTrue("fab_glyph_close present", closeIdx>linesIdx);

		String linesBlock=xml.substring(linesIdx, closeIdx);
		String closeBlock=xml.substring(closeIdx);
		assertTrue("fab_glyph_lines must tint with ?colorM3OnPrimary",
				linesBlock.contains("android:tint=\"?colorM3OnPrimary\""));
		assertTrue("fab_glyph_close must tint with ?colorM3OnPrimary",
				closeBlock.contains("android:tint=\"?colorM3OnPrimary\""));
		assertFalse("nav_menu.xml must not hardcode mammut_on_brand_fab",
				xml.contains("mammut_on_brand_fab"));
	}
}
