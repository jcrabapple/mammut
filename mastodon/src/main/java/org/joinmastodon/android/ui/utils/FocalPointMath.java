package org.joinmastodon.android.ui.utils;

import android.graphics.PointF;

import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Pure math, coordinate conversion, formatting, and draft parsing helpers for
 * Mastodon media focal points.
 *
 * <p>Mastodon API focal coordinates are normalized to {@code [-1.0, 1.0]}:
 * {@code x = -1.0} is left, {@code x = +1.0} is right;
 * {@code y = +1.0} is top, {@code y = -1.0} is bottom;
 * {@code (0.0, 0.0)} is geometric center.</p>
 */
public final class FocalPointMath{
	public static final float DEFAULT_PREVIEW_ASPECT=16f/9f;
	public static final float KEYBOARD_STEP=0.10f;
	public static final float KEYBOARD_FINE_STEP=0.05f;
	public static final float PICKER_HEIGHT_FRACTION=0.45f;
	public static final int PICKER_MIN_HEIGHT_DP=160;
	public static final int PICKER_MAX_HEIGHT_DP=320;
	private static final float REGION_THRESHOLD=1f/3f;
	private static final float CENTER_EPSILON=1e-4f;
	private static final String LEGACY_UNSET_SENTINEL="-1,-1";

	public enum Region{
		TOP_LEFT,
		TOP_CENTER,
		TOP_RIGHT,
		CENTER_LEFT,
		CENTER,
		CENTER_RIGHT,
		BOTTOM_LEFT,
		BOTTOM_CENTER,
		BOTTOM_RIGHT
	}

	private FocalPointMath(){}

	public static final class CropTransform{
		public final float scale;
		public final float dx;
		public final float dy;

		public CropTransform(float scale, float dx, float dy){
			this.scale=scale;
			this.dx=dx;
			this.dy=dy;
		}
	}

	public static final class RectBounds{
		public final float left;
		public final float top;
		public final float right;
		public final float bottom;

		public RectBounds(float left, float top, float right, float bottom){
			this.left=left;
			this.top=top;
			this.right=right;
			this.bottom=bottom;
		}
	}

	public static float clamp(float value, float min, float max){
		if(Float.isNaN(value))
			return min;
		return Math.max(min, Math.min(max, value));
	}

	public static float normalizeZero(float value){
		return Math.abs(value)<0.0005f ? 0f : value;
	}

	public static boolean isValidCoordinate(float x, float y){
		return Float.isFinite(x) && Float.isFinite(y);
	}

	public static boolean isDefaultFocus(float x, float y){
		if(!isValidCoordinate(x, y))
			return true;
		return Math.abs(x)<CENTER_EPSILON && Math.abs(y)<CENTER_EPSILON;
	}

	/**
	 * Converts Mastodon focus X ({@code [-1, 1]}, left-to-right) to image fraction ({@code [0, 1]}, left-to-right).
	 */
	public static float toNormalizedX(float focusX){
		if(!Float.isFinite(focusX))
			return 0.5f;
		return (clamp(focusX, -1f, 1f)+1f)*0.5f;
	}

	/**
	 * Converts Mastodon focus Y ({@code [-1, 1]}, bottom-to-top) to Android image fraction ({@code [0, 1]}, top-to-bottom).
	 */
	public static float toNormalizedY(float focusY){
		if(!Float.isFinite(focusY))
			return 0.5f;
		return (1f-clamp(focusY, -1f, 1f))*0.5f;
	}

	/**
	 * Converts Android image fraction X ({@code [0, 1]}, left-to-right) to Mastodon focus X ({@code [-1, 1]}).
	 */
	public static float fromNormalizedX(float normX){
		if(!Float.isFinite(normX))
			return 0f;
		return normalizeZero(clamp(normX, 0f, 1f)*2f-1f);
	}

	/**
	 * Converts Android image fraction Y ({@code [0, 1]}, top-to-bottom) to Mastodon focus Y ({@code [-1, 1]}, bottom-to-top).
	 */
	public static float fromNormalizedY(float normY){
		if(!Float.isFinite(normY))
			return 0f;
		return normalizeZero(1f-clamp(normY, 0f, 1f)*2f);
	}

	/**
	 * Computes a clamped center-crop-style scale and translation matrix centering the given
	 * Mastodon focal point inside the view without ever exposing background gaps.
	 */
	@Nullable
	public static CropTransform computeCropTransform(int viewWidth, int viewHeight, int drawableWidth, int drawableHeight, float focusX, float focusY){
		if(viewWidth<=0 || viewHeight<=0 || drawableWidth<=0 || drawableHeight<=0)
			return null;

		float scaleX=(float) viewWidth/drawableWidth;
		float scaleY=(float) viewHeight/drawableHeight;
		float scale=Math.max(scaleX, scaleY);

		float scaledWidth=drawableWidth*scale;
		float scaledHeight=drawableHeight*scale;

		float normX=toNormalizedX(focusX);
		float normY=toNormalizedY(focusY);

		float focalPxX=normX*scaledWidth;
		float focalPxY=normY*scaledHeight;

		float minDx=viewWidth-scaledWidth;
		float minDy=viewHeight-scaledHeight;

		float dx=clamp(viewWidth*0.5f-focalPxX, Math.min(0f, minDx), 0f);
		float dy=clamp(viewHeight*0.5f-focalPxY, Math.min(0f, minDy), 0f);

		return new CropTransform(scale, normalizeZero(dx), normalizeZero(dy));
	}

	/**
	 * Computes a clamped aspect-ratio crop guide rectangle inside an image displayed at
	 * {@code (imgLeft, imgTop, imgWidth, imgHeight)} centered as closely as possible on {@code (focusX, focusY)}.
	 */
	@Nullable
	public static RectBounds computeCropPreviewRect(float imgLeft, float imgTop, float imgWidth, float imgHeight, float focusX, float focusY, float targetAspect){
		if(imgWidth<=0f || imgHeight<=0f || targetAspect<=0f || !Float.isFinite(targetAspect))
			return null;

		float imgAspect=imgWidth/imgHeight;
		float cropW, cropH;
		if(imgAspect>targetAspect){
			cropH=imgHeight;
			cropW=imgHeight*targetAspect;
		}else{
			cropW=imgWidth;
			cropH=imgWidth/targetAspect;
		}

		float centerX=imgLeft+toNormalizedX(focusX)*imgWidth;
		float centerY=imgTop+toNormalizedY(focusY)*imgHeight;

		float left=clamp(centerX-cropW*0.5f, imgLeft, imgLeft+imgWidth-cropW);
		float top=clamp(centerY-cropH*0.5f, imgTop, imgTop+imgHeight-cropH);

		return new RectBounds(left, top, left+cropW, top+cropH);
	}

	/**
	 * Formats Mastodon focal coordinates as {@code "x,y"} using {@link Locale#US}.
	 */
	public static String formatFocus(float x, float y){
		float cx=normalizeZero(clamp(x, -1f, 1f));
		float cy=normalizeZero(clamp(y, -1f, 1f));
		return String.format(Locale.US, "%.2f,%.2f", cx, cy);
	}

	/**
	 * Formats an optional {@link PointF} focal point as {@code "x,y"} using {@link Locale#US},
	 * or returns {@code null} when unset or non-finite.
	 */
	@Nullable
	public static String formatFocus(@Nullable PointF focus){
		if(focus==null || !isValidCoordinate(focus.x, focus.y))
			return null;
		return formatFocus(focus.x, focus.y);
	}

	/**
	 * Parses a persisted draft focal point string ({@code "x,y"}) into a 2-element {@code float[]}
	 * {@code {x, y}}, treating {@code null}, empty strings, malformed values, and the legacy
	 * {@code "-1,-1"} sentinel as unset ({@code null}).
	 */
	@Nullable
	public static float[] parseDraftFocus(@Nullable String raw){
		if(raw==null)
			return null;
		String trimmed=raw.trim();
		if(trimmed.isEmpty() || LEGACY_UNSET_SENTINEL.equals(trimmed))
			return null;
		int comma=trimmed.indexOf(',');
		if(comma<=0 || comma>=trimmed.length()-1 || trimmed.indexOf(',', comma+1)>=0)
			return null;
		try{
			float x=Float.parseFloat(trimmed.substring(0, comma).trim());
			float y=Float.parseFloat(trimmed.substring(comma+1).trim());
			if(!isValidCoordinate(x, y))
				return null;
			return new float[]{normalizeZero(clamp(x, -1f, 1f)), normalizeZero(clamp(y, -1f, 1f))};
		}catch(NumberFormatException ignored){
			return null;
		}
	}

	@Nullable
	public static PointF parseDraftFocusPoint(@Nullable String raw){
		float[] coords=parseDraftFocus(raw);
		return coords!=null ? new PointF(coords[0], coords[1]) : null;
	}

	/**
	 * Nudges a Mastodon focal coordinate by {@code delta}, clamping to {@code [-1.0, 1.0]}
	 * and normalizing near-zero values to {@code 0f}.
	 */
	public static float nudgeCoordinate(float current, float delta){
		float base=Float.isFinite(current) ? clamp(current, -1f, 1f) : 0f;
		float step=Float.isFinite(delta) ? delta : 0f;
		return normalizeZero(clamp(base+step, -1f, 1f));
	}

	/**
	 * Computes the maximum height in pixels for {@code FocalPointPickerView} as a fraction
	 * of the current display height, clamped between {@code minHeightPx} and {@code maxHeightPx}.
	 */
	public static int computePickerMaxHeightPx(int displayHeightPx, int minHeightPx, int maxHeightPx){
		int lower=Math.min(minHeightPx, maxHeightPx);
		int upper=Math.max(minHeightPx, maxHeightPx);
		if(displayHeightPx<=0)
			return upper;
		int target=Math.round(displayHeightPx*PICKER_HEIGHT_FRACTION);
		return Math.max(lower, Math.min(upper, target));
	}

	/**
	 * Converts Mastodon focus X ({@code [-1, 1]}, left-to-right) to an integer percentage {@code [0, 100]}.
	 */
	public static int toHorizontalPercent(float focusX){
		return Math.round(toNormalizedX(focusX)*100f);
	}

	/**
	 * Converts Mastodon focus Y ({@code [-1, 1]}, bottom-to-top) to an integer top-to-bottom percentage {@code [0, 100]}.
	 */
	public static int toVerticalPercent(float focusY){
		return Math.round(toNormalizedY(focusY)*100f);
	}

	/**
	 * Classifies a Mastodon focal point {@code (focusX, focusY)} into one of 9 readable regions.
	 */
	public static Region classifyRegion(float focusX, float focusY){
		float x=Float.isFinite(focusX) ? clamp(focusX, -1f, 1f) : 0f;
		float y=Float.isFinite(focusY) ? clamp(focusY, -1f, 1f) : 0f;

		int col=x<-REGION_THRESHOLD ? 0 : (x>REGION_THRESHOLD ? 2 : 1);
		// Remember Mastodon Y: +1 is top, -1 is bottom
		int row=y>REGION_THRESHOLD ? 0 : (y<-REGION_THRESHOLD ? 2 : 1);

		return switch(row*3+col){
			case 0 -> Region.TOP_LEFT;
			case 1 -> Region.TOP_CENTER;
			case 2 -> Region.TOP_RIGHT;
			case 3 -> Region.CENTER_LEFT;
			case 5 -> Region.CENTER_RIGHT;
			case 6 -> Region.BOTTOM_LEFT;
			case 7 -> Region.BOTTOM_CENTER;
			case 8 -> Region.BOTTOM_RIGHT;
			default -> Region.CENTER;
		};
	}
}
