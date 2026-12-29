package org.joinmastodon.android.ui.utils;

import org.junit.Test;

import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class FocalPointMathTest{
	private static final float EPS=1e-4f;

	@Test
	public void coordinateConversionInvertsYAxis(){
		// Mastodon: x in [-1, 1] left-to-right, y in [-1, 1] bottom-to-top
		assertEquals(0f, FocalPointMath.toNormalizedX(-1f), EPS);
		assertEquals(0.5f, FocalPointMath.toNormalizedX(0f), EPS);
		assertEquals(1f, FocalPointMath.toNormalizedX(1f), EPS);

		assertEquals(0f, FocalPointMath.toNormalizedY(1f), EPS);   // top
		assertEquals(0.5f, FocalPointMath.toNormalizedY(0f), EPS); // center
		assertEquals(1f, FocalPointMath.toNormalizedY(-1f), EPS);  // bottom

		// Reverse conversion (Android view [0, 1] top-to-bottom -> Mastodon [-1, 1] bottom-to-top)
		assertEquals(-1f, FocalPointMath.fromNormalizedX(0f), EPS);
		assertEquals(0f, FocalPointMath.fromNormalizedX(0.5f), EPS);
		assertEquals(1f, FocalPointMath.fromNormalizedX(1f), EPS);

		assertEquals(1f, FocalPointMath.fromNormalizedY(0f), EPS);   // top
		assertEquals(0f, FocalPointMath.fromNormalizedY(0.5f), EPS); // center
		assertEquals(-1f, FocalPointMath.fromNormalizedY(1f), EPS);  // bottom
	}

	@Test
	public void coordinateConversionClampsOutOfRangeAndHandlesNonFinite(){
		assertEquals(0f, FocalPointMath.toNormalizedX(-2.5f), EPS);
		assertEquals(1f, FocalPointMath.toNormalizedX(3.0f), EPS);
		assertEquals(0.5f, FocalPointMath.toNormalizedX(Float.NaN), EPS);
		assertEquals(0.5f, FocalPointMath.toNormalizedY(Float.POSITIVE_INFINITY), EPS);

		assertEquals(-1f, FocalPointMath.fromNormalizedX(-0.5f), EPS);
		assertEquals(1f, FocalPointMath.fromNormalizedX(1.5f), EPS);
		assertEquals(1f, FocalPointMath.fromNormalizedY(-0.5f), EPS);
		assertEquals(-1f, FocalPointMath.fromNormalizedY(1.5f), EPS);
	}

	@Test
	public void defaultFocusDetection(){
		assertTrue(FocalPointMath.isDefaultFocus(0f, 0f));
		assertTrue(FocalPointMath.isDefaultFocus(-0f, 0f));
		assertTrue(FocalPointMath.isDefaultFocus(Float.NaN, 0f));
		assertFalse(FocalPointMath.isDefaultFocus(0.01f, 0f));
		assertFalse(FocalPointMath.isDefaultFocus(0f, -0.5f));
	}

	@Test
	public void cropTransformPortraitClampsWithoutGaps(){
		// Tall portrait 1000x2000 in 400x300 tile -> scale = 0.4, scaled = 400x800
		FocalPointMath.CropTransform top=FocalPointMath.computeCropTransform(400, 300, 1000, 2000, 0f, 1f);
		assertNotNull(top);
		assertEquals(0.4f, top.scale, EPS);
		assertEquals(0f, top.dx, EPS);
		assertEquals(0f, top.dy, EPS);

		FocalPointMath.CropTransform bottom=FocalPointMath.computeCropTransform(400, 300, 1000, 2000, 0f, -1f);
		assertNotNull(bottom);
		assertEquals(0.4f, bottom.scale, EPS);
		assertEquals(0f, bottom.dx, EPS);
		assertEquals(-500f, bottom.dy, EPS);

		FocalPointMath.CropTransform center=FocalPointMath.computeCropTransform(400, 300, 1000, 2000, 0f, 0f);
		assertNotNull(center);
		assertEquals(0f, center.dx, EPS);
		assertEquals(-250f, center.dy, EPS);

		// Upper portrait face (y = +0.5 -> normY = 0.25 -> focalPxY = 200 -> dy = 150 - 200 = -50)
		FocalPointMath.CropTransform face=FocalPointMath.computeCropTransform(400, 300, 1000, 2000, 0f, 0.5f);
		assertNotNull(face);
		assertEquals(0f, face.dx, EPS);
		assertEquals(-50f, face.dy, EPS);
	}

	@Test
	public void cropTransformLandscapeClampsWithoutGaps(){
		// Wide landscape 2000x1000 in 300x300 tile -> scale = 0.3, scaled = 600x300
		FocalPointMath.CropTransform left=FocalPointMath.computeCropTransform(300, 300, 2000, 1000, -1f, 0f);
		assertNotNull(left);
		assertEquals(0.3f, left.scale, EPS);
		assertEquals(0f, left.dx, EPS);
		assertEquals(0f, left.dy, EPS);

		FocalPointMath.CropTransform right=FocalPointMath.computeCropTransform(300, 300, 2000, 1000, 1f, 0f);
		assertNotNull(right);
		assertEquals(-300f, right.dx, EPS);
		assertEquals(0f, right.dy, EPS);

		// Extreme out-of-range coordinates must still never produce edge gaps
		FocalPointMath.CropTransform extreme=FocalPointMath.computeCropTransform(300, 300, 2000, 1000, 5f, -5f);
		assertNotNull(extreme);
		assertTrue(extreme.dx<=0f && extreme.dx>=-300f);
		assertTrue(extreme.dy<=0f && extreme.dy>=0f);
	}

	@Test
	public void cropTransformRejectsInvalidDimensions(){
		assertNull(FocalPointMath.computeCropTransform(0, 300, 1000, 1000, 0f, 0f));
		assertNull(FocalPointMath.computeCropTransform(300, 0, 1000, 1000, 0f, 0f));
		assertNull(FocalPointMath.computeCropTransform(300, 300, 0, 1000, 0f, 0f));
		assertNull(FocalPointMath.computeCropTransform(300, 300, 1000, -1, 0f, 0f));
	}

	@Test
	public void cropPreviewRectStaysClampedWithinImageBounds(){
		// Portrait image displayed at (50, 20, 200x400) with 16:9 guide
		FocalPointMath.RectBounds topCrop=FocalPointMath.computeCropPreviewRect(50f, 20f, 200f, 400f, 0f, 1f, 16f/9f);
		assertNotNull(topCrop);
		assertEquals(50f, topCrop.left, EPS);
		assertEquals(250f, topCrop.right, EPS);
		assertEquals(20f, topCrop.top, EPS);
		assertEquals(20f+200f/(16f/9f), topCrop.bottom, EPS);

		FocalPointMath.RectBounds bottomCrop=FocalPointMath.computeCropPreviewRect(50f, 20f, 200f, 400f, 0f, -1f, 16f/9f);
		assertNotNull(bottomCrop);
		assertEquals(420f, bottomCrop.bottom, EPS);
		assertTrue(bottomCrop.top>=20f);
	}

	@Test
	public void formatFocusAlwaysUsesLocaleUsDecimalSeparator(){
		Locale previous=Locale.getDefault();
		try{
			Locale.setDefault(Locale.FRANCE); // uses comma decimal separator
			assertEquals("0.25,-0.75", FocalPointMath.formatFocus(0.25f, -0.75f));
			assertEquals("0.00,0.00", FocalPointMath.formatFocus(-0.0f, -0.0f));
			assertEquals("-1.00,1.00", FocalPointMath.formatFocus(-2.5f, 3.0f));
		}finally{
			Locale.setDefault(previous);
		}
		assertNull(FocalPointMath.formatFocus(null));
	}

	@Test
	public void parseDraftFocusMigratesLegacySentinelAndParsesValidValues(){
		// Unset and legacy "-1,-1" sentinel
		assertNull(FocalPointMath.parseDraftFocus(null));
		assertNull(FocalPointMath.parseDraftFocus(""));
		assertNull(FocalPointMath.parseDraftFocus("   "));
		assertNull(FocalPointMath.parseDraftFocus("-1,-1"));
		assertNull(FocalPointMath.parseDraftFocus(" -1,-1 "));

		// Malformed values
		assertNull(FocalPointMath.parseDraftFocus("invalid"));
		assertNull(FocalPointMath.parseDraftFocus("0.1,0.2,0.3"));
		assertNull(FocalPointMath.parseDraftFocus("NaN,0.0"));
		assertNull(FocalPointMath.parseDraftFocus("0.5,"));

		// Valid formatted values including explicit bottom-left "-1.00,-1.00"
		float[] bl=FocalPointMath.parseDraftFocus("-1.00,-1.00");
		assertNotNull(bl);
		assertEquals(-1f, bl[0], EPS);
		assertEquals(-1f, bl[1], EPS);

		float[] valid=FocalPointMath.parseDraftFocus("0.35,-0.60");
		assertNotNull(valid);
		assertEquals(0.35f, valid[0], EPS);
		assertEquals(-0.60f, valid[1], EPS);

		float[] clamped=FocalPointMath.parseDraftFocus("2.0,-3.0");
		assertNotNull(clamped);
		assertEquals(1f, clamped[0], EPS);
		assertEquals(-1f, clamped[1], EPS);
	}

	@Test
	public void nudgeCoordinateStepsAndClampsAtBounds(){
		assertEquals(0.10f, FocalPointMath.nudgeCoordinate(0f, FocalPointMath.KEYBOARD_STEP), EPS);
		assertEquals(-0.10f, FocalPointMath.nudgeCoordinate(0f, -FocalPointMath.KEYBOARD_STEP), EPS);
		assertEquals(0.05f, FocalPointMath.nudgeCoordinate(0f, FocalPointMath.KEYBOARD_FINE_STEP), EPS);
		assertEquals(-0.05f, FocalPointMath.nudgeCoordinate(0f, -FocalPointMath.KEYBOARD_FINE_STEP), EPS);

		// Clamping at [-1, 1]
		assertEquals(1f, FocalPointMath.nudgeCoordinate(0.95f, FocalPointMath.KEYBOARD_STEP), EPS);
		assertEquals(-1f, FocalPointMath.nudgeCoordinate(-0.95f, -FocalPointMath.KEYBOARD_STEP), EPS);
		assertEquals(1f, FocalPointMath.nudgeCoordinate(1f, FocalPointMath.KEYBOARD_STEP), EPS);
		assertEquals(-1f, FocalPointMath.nudgeCoordinate(-1f, -FocalPointMath.KEYBOARD_STEP), EPS);

		// Returning to zero normalizes floating point drift
		float moved=FocalPointMath.nudgeCoordinate(0f, FocalPointMath.KEYBOARD_STEP);
		moved=FocalPointMath.nudgeCoordinate(moved, FocalPointMath.KEYBOARD_STEP);
		moved=FocalPointMath.nudgeCoordinate(moved, FocalPointMath.KEYBOARD_STEP);
		moved=FocalPointMath.nudgeCoordinate(moved, -FocalPointMath.KEYBOARD_STEP);
		moved=FocalPointMath.nudgeCoordinate(moved, -FocalPointMath.KEYBOARD_STEP);
		moved=FocalPointMath.nudgeCoordinate(moved, -FocalPointMath.KEYBOARD_STEP);
		assertEquals(0f, moved, 0f);

		// Non-finite inputs handled safely
		assertEquals(0.10f, FocalPointMath.nudgeCoordinate(Float.NaN, FocalPointMath.KEYBOARD_STEP), EPS);
		assertEquals(0.5f, FocalPointMath.nudgeCoordinate(0.5f, Float.NaN), EPS);
	}

	@Test
	public void computePickerMaxHeightPxClampsToViewportBounds(){
		// 360dp landscape viewport at 1x density -> 45% = 162px (within [160, 320])
		assertEquals(162, FocalPointMath.computePickerMaxHeightPx(360, 160, 320));
		// 420dp split-screen viewport -> 45% = 189px
		assertEquals(189, FocalPointMath.computePickerMaxHeightPx(420, 160, 320));
		// 800dp portrait viewport -> 45% = 360px -> capped at 320px
		assertEquals(320, FocalPointMath.computePickerMaxHeightPx(800, 160, 320));
		// 300dp ultra-compact viewport -> 45% = 135px -> floored at 160px
		assertEquals(160, FocalPointMath.computePickerMaxHeightPx(300, 160, 320));
		// Invalid display height falls back to max
		assertEquals(320, FocalPointMath.computePickerMaxHeightPx(0, 160, 320));
	}

	@Test
	public void percentageHelpersMapMastodonCoordinatesToZeroThroughHundred(){
		assertEquals(0, FocalPointMath.toHorizontalPercent(-1f));
		assertEquals(50, FocalPointMath.toHorizontalPercent(0f));
		assertEquals(100, FocalPointMath.toHorizontalPercent(1f));
		assertEquals(50, FocalPointMath.toHorizontalPercent(Float.NaN));

		// Vertical: +1 is top (0%), 0 is center (50%), -1 is bottom (100%)
		assertEquals(0, FocalPointMath.toVerticalPercent(1f));
		assertEquals(50, FocalPointMath.toVerticalPercent(0f));
		assertEquals(100, FocalPointMath.toVerticalPercent(-1f));
		assertEquals(50, FocalPointMath.toVerticalPercent(Float.POSITIVE_INFINITY));
	}

	@Test
	public void classifyRegionCoversAllNineRegionsAndEdgeCases(){
		assertEquals(FocalPointMath.Region.TOP_LEFT, FocalPointMath.classifyRegion(-0.8f, 0.8f));
		assertEquals(FocalPointMath.Region.TOP_CENTER, FocalPointMath.classifyRegion(0f, 0.8f));
		assertEquals(FocalPointMath.Region.TOP_RIGHT, FocalPointMath.classifyRegion(0.8f, 0.8f));

		assertEquals(FocalPointMath.Region.CENTER_LEFT, FocalPointMath.classifyRegion(-0.8f, 0f));
		assertEquals(FocalPointMath.Region.CENTER, FocalPointMath.classifyRegion(0f, 0f));
		assertEquals(FocalPointMath.Region.CENTER_RIGHT, FocalPointMath.classifyRegion(0.8f, 0f));

		assertEquals(FocalPointMath.Region.BOTTOM_LEFT, FocalPointMath.classifyRegion(-0.8f, -0.8f));
		assertEquals(FocalPointMath.Region.BOTTOM_CENTER, FocalPointMath.classifyRegion(0f, -0.8f));
		assertEquals(FocalPointMath.Region.BOTTOM_RIGHT, FocalPointMath.classifyRegion(0.8f, -0.8f));

		// Boundary values within center third remain CENTER
		assertEquals(FocalPointMath.Region.CENTER, FocalPointMath.classifyRegion(0.3f, -0.3f));
		// Non-finite falls back to CENTER
		assertEquals(FocalPointMath.Region.CENTER, FocalPointMath.classifyRegion(Float.NaN, Float.NaN));
	}
}
