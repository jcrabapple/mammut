package org.joinmastodon.android.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import org.joinmastodon.android.R;
import org.joinmastodon.android.ui.utils.FocalPointMath;
import org.joinmastodon.android.ui.utils.UiUtils;

import me.grishka.appkit.utils.V;

/**
 * Interactive full-image view for choosing a Mastodon focal point via tap, drag,
 * or keyboard/D-pad arrow keys, displaying a live 16:9 crop preview frame,
 * crosshair reticle, keyboard focus ring, and TalkBack state announcements.
 */
public class FocalPointPickerView extends ImageView{
	private float focusX=0f;
	private float focusY=0f;

	private final RectF imageBounds=new RectF();
	private final RectF focusRingBounds=new RectF();
	private final Paint scrimPaint=new Paint();
	private final Paint framePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint reticleShadowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint reticlePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint focusOutlinePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint focusInnerOutlinePaint=new Paint(Paint.ANTI_ALIAS_FLAG);

	public FocalPointPickerView(Context context){
		super(context);
		init();
	}

	public FocalPointPickerView(Context context, @Nullable AttributeSet attrs){
		super(context, attrs);
		init();
	}

	public FocalPointPickerView(Context context, @Nullable AttributeSet attrs, int defStyleAttr){
		super(context, attrs, defStyleAttr);
		init();
	}

	private void init(){
		setScaleType(ScaleType.FIT_CENTER);
		setFocusable(true);

		scrimPaint.setColor(0x88000000);
		scrimPaint.setStyle(Paint.Style.FILL);

		framePaint.setColor(0xE6FFFFFF);
		framePaint.setStyle(Paint.Style.STROKE);
		framePaint.setStrokeWidth(V.dp(1.5f));

		reticleShadowPaint.setColor(0x99000000);
		reticleShadowPaint.setStyle(Paint.Style.STROKE);
		reticleShadowPaint.setStrokeWidth(V.dp(4));

		reticlePaint.setColor(0xFFFFFFFF);
		reticlePaint.setStyle(Paint.Style.STROKE);
		reticlePaint.setStrokeWidth(V.dp(2));

		focusOutlinePaint.setColor(UiUtils.getThemeColor(getContext(), R.attr.colorM3Primary));
		focusOutlinePaint.setStyle(Paint.Style.STROKE);
		focusOutlinePaint.setStrokeWidth(V.dp(3));

		focusInnerOutlinePaint.setColor(0xE6FFFFFF);
		focusInnerOutlinePaint.setStyle(Paint.Style.STROKE);
		focusInnerOutlinePaint.setStrokeWidth(V.dp(1));

		updateAccessibilityState();
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec){
		int displayHeightPx=getResources().getDisplayMetrics().heightPixels;
		int maxHeightPx=FocalPointMath.computePickerMaxHeightPx(
				displayHeightPx,
				V.dp(FocalPointMath.PICKER_MIN_HEIGHT_DP),
				V.dp(FocalPointMath.PICKER_MAX_HEIGHT_DP)
		);
		int heightMode=MeasureSpec.getMode(heightMeasureSpec);
		int heightSize=MeasureSpec.getSize(heightMeasureSpec);
		int desiredHeight=switch(heightMode){
			case MeasureSpec.EXACTLY, MeasureSpec.AT_MOST -> Math.min(heightSize, maxHeightPx);
			default -> maxHeightPx;
		};
		super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(desiredHeight, MeasureSpec.EXACTLY));
	}

	@Override
	protected void onFocusChanged(boolean gainFocus, int direction, @Nullable Rect previouslyFocusedRect){
		super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
		if(gainFocus){
			updateAccessibilityState();
		}
		invalidate();
	}

	public void setFocalPoint(@Nullable PointF focus){
		if(focus==null || !FocalPointMath.isValidCoordinate(focus.x, focus.y)){
			focusX=0f;
			focusY=0f;
		}else{
			focusX=FocalPointMath.normalizeZero(FocalPointMath.clamp(focus.x, -1f, 1f));
			focusY=FocalPointMath.normalizeZero(FocalPointMath.clamp(focus.y, -1f, 1f));
		}
		updateAccessibilityState();
		invalidate();
	}

	@NonNull
	public PointF getFocalPoint(){
		return new PointF(focusX, focusY);
	}

	public void resetFocalPoint(){
		focusX=0f;
		focusY=0f;
		updateAccessibilityState();
		invalidate();
	}

	public void announceReset(){
		String state=getFormattedFocalPointState();
		announceForAccessibility(getContext().getString(R.string.focal_point_reset_announcement, state));
	}

	@NonNull
	public String getFormattedFocalPointState(){
		FocalPointMath.Region region=FocalPointMath.classifyRegion(focusX, focusY);
		String regionLabel=getContext().getString(getRegionStringRes(region));
		int xPercent=FocalPointMath.toHorizontalPercent(focusX);
		int yPercent=FocalPointMath.toVerticalPercent(focusY);
		return getContext().getString(R.string.focal_point_state_description, regionLabel, xPercent, yPercent);
	}

	@StringRes
	private static int getRegionStringRes(FocalPointMath.Region region){
		return switch(region){
			case TOP_LEFT -> R.string.focal_point_region_top_left;
			case TOP_CENTER -> R.string.focal_point_region_top_center;
			case TOP_RIGHT -> R.string.focal_point_region_top_right;
			case CENTER_LEFT -> R.string.focal_point_region_center_left;
			case CENTER -> R.string.focal_point_region_center;
			case CENTER_RIGHT -> R.string.focal_point_region_center_right;
			case BOTTOM_LEFT -> R.string.focal_point_region_bottom_left;
			case BOTTOM_CENTER -> R.string.focal_point_region_bottom_center;
			case BOTTOM_RIGHT -> R.string.focal_point_region_bottom_right;
		};
	}

	private void updateAccessibilityState(){
		String state=getFormattedFocalPointState();
		String baseLabel=getContext().getString(R.string.focal_point_picker_label);
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			setContentDescription(baseLabel);
			setStateDescription(state);
		}else{
			setContentDescription(getContext().getString(R.string.focal_point_content_description_with_state, baseLabel, state));
		}
	}

	private void announceCurrentFocalPoint(){
		if(Build.VERSION.SDK_INT<Build.VERSION_CODES.R || (!isFocused() && !isAccessibilityFocused())){
			announceForAccessibility(getFormattedFocalPointState());
		}
	}

	private boolean nudgeFocalPoint(float dx, float dy){
		float newX=FocalPointMath.nudgeCoordinate(focusX, dx);
		float newY=FocalPointMath.nudgeCoordinate(focusY, dy);
		if(newX==focusX && newY==focusY)
			return false;
		focusX=newX;
		focusY=newY;
		updateAccessibilityState();
		invalidate();
		announceCurrentFocalPoint();
		return true;
	}

	@Override
	public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
		super.onInitializeAccessibilityNodeInfo(info);
		Context ctx=getContext();
		if(focusY<1f){
			info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
					R.id.action_focal_point_move_up,
					ctx.getString(R.string.focal_point_action_move_up)
			));
		}
		if(focusY>-1f){
			info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
					R.id.action_focal_point_move_down,
					ctx.getString(R.string.focal_point_action_move_down)
			));
		}
		if(focusX>-1f){
			info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
					R.id.action_focal_point_move_left,
					ctx.getString(R.string.focal_point_action_move_left)
			));
		}
		if(focusX<1f){
			info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
					R.id.action_focal_point_move_right,
					ctx.getString(R.string.focal_point_action_move_right)
			));
		}
		if(!FocalPointMath.isDefaultFocus(focusX, focusY)){
			info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
					R.id.action_focal_point_reset,
					ctx.getString(R.string.focal_point_action_reset)
			));
		}
	}

	@Override
	public boolean performAccessibilityAction(int action, @Nullable Bundle arguments){
		if(action==R.id.action_focal_point_move_up){
			return nudgeFocalPoint(0f, FocalPointMath.KEYBOARD_STEP);
		}
		if(action==R.id.action_focal_point_move_down){
			return nudgeFocalPoint(0f, -FocalPointMath.KEYBOARD_STEP);
		}
		if(action==R.id.action_focal_point_move_left){
			return nudgeFocalPoint(-FocalPointMath.KEYBOARD_STEP, 0f);
		}
		if(action==R.id.action_focal_point_move_right){
			return nudgeFocalPoint(FocalPointMath.KEYBOARD_STEP, 0f);
		}
		if(action==R.id.action_focal_point_reset){
			if(FocalPointMath.isDefaultFocus(focusX, focusY))
				return false;
			resetFocalPoint();
			if(Build.VERSION.SDK_INT<Build.VERSION_CODES.R || (!isFocused() && !isAccessibilityFocused()))
				announceReset();
			return true;
		}
		return super.performAccessibilityAction(action, arguments);
	}

	private boolean computeDisplayedImageBounds(RectF out){
		Drawable d=getDrawable();
		if(d==null)
			return false;
		int dw=d.getIntrinsicWidth();
		int dh=d.getIntrinsicHeight();
		if(dw<=0 || dh<=0)
			return false;
		out.set(0f, 0f, dw, dh);
		Matrix m=getImageMatrix();
		if(m!=null)
			m.mapRect(out);
		out.offset(getPaddingLeft(), getPaddingTop());
		return out.width()>0f && out.height()>0f;
	}

	@Override
	public boolean onKeyDown(int keyCode, KeyEvent event){
		float step=event.isShiftPressed() ? FocalPointMath.KEYBOARD_FINE_STEP : FocalPointMath.KEYBOARD_STEP;
		float dx=0f;
		float dy=0f;
		switch(keyCode){
			case KeyEvent.KEYCODE_DPAD_LEFT -> dx=-step;
			case KeyEvent.KEYCODE_DPAD_RIGHT -> dx=step;
			case KeyEvent.KEYCODE_DPAD_UP -> dy=step;
			case KeyEvent.KEYCODE_DPAD_DOWN -> dy=-step;
			default -> {
				return super.onKeyDown(keyCode, event);
			}
		}
		if(!nudgeFocalPoint(dx, dy))
			return super.onKeyDown(keyCode, event);
		return true;
	}

	@Override
	public boolean onTouchEvent(MotionEvent event){
		if(!computeDisplayedImageBounds(imageBounds))
			return super.onTouchEvent(event);

		switch(event.getActionMasked()){
			case MotionEvent.ACTION_DOWN -> {
				ViewParent parent=getParent();
				if(parent!=null)
					parent.requestDisallowInterceptTouchEvent(true);
				updateFocusFromTouch(event.getX(), event.getY());
				return true;
			}
			case MotionEvent.ACTION_MOVE -> {
				ViewParent parent=getParent();
				if(parent!=null)
					parent.requestDisallowInterceptTouchEvent(true);
				updateFocusFromTouch(event.getX(), event.getY());
				return true;
			}
			case MotionEvent.ACTION_UP -> {
				ViewParent parent=getParent();
				if(parent!=null)
					parent.requestDisallowInterceptTouchEvent(false);
				updateFocusFromTouch(event.getX(), event.getY());
				updateAccessibilityState();
				announceCurrentFocalPoint();
				performClick();
				return true;
			}
			case MotionEvent.ACTION_CANCEL -> {
				ViewParent parent=getParent();
				if(parent!=null)
					parent.requestDisallowInterceptTouchEvent(false);
				updateAccessibilityState();
				return true;
			}
			default -> {
				return super.onTouchEvent(event);
			}
		}
	}

	@Override
	public boolean performClick(){
		return super.performClick();
	}

	private void updateFocusFromTouch(float touchX, float touchY){
		float normX=(touchX-imageBounds.left)/imageBounds.width();
		float normY=(touchY-imageBounds.top)/imageBounds.height();
		focusX=FocalPointMath.fromNormalizedX(normX);
		focusY=FocalPointMath.fromNormalizedY(normY);
		invalidate();
	}

	@Override
	protected void onDraw(Canvas canvas){
		super.onDraw(canvas);
		if(computeDisplayedImageBounds(imageBounds)){
			// Draw live 16:9 crop preview frame and dim outside areas
			FocalPointMath.RectBounds crop=FocalPointMath.computeCropPreviewRect(
					imageBounds.left, imageBounds.top,
					imageBounds.width(), imageBounds.height(),
					focusX, focusY,
					FocalPointMath.DEFAULT_PREVIEW_ASPECT
			);
			if(crop!=null){
				// Top scrim
				if(crop.top>imageBounds.top)
					canvas.drawRect(imageBounds.left, imageBounds.top, imageBounds.right, crop.top, scrimPaint);
				// Bottom scrim
				if(crop.bottom<imageBounds.bottom)
					canvas.drawRect(imageBounds.left, crop.bottom, imageBounds.right, imageBounds.bottom, scrimPaint);
				// Left scrim
				if(crop.left>imageBounds.left)
					canvas.drawRect(imageBounds.left, crop.top, crop.left, crop.bottom, scrimPaint);
				// Right scrim
				if(crop.right<imageBounds.right)
					canvas.drawRect(crop.right, crop.top, imageBounds.right, crop.bottom, scrimPaint);

				canvas.drawRect(crop.left, crop.top, crop.right, crop.bottom, framePaint);
			}

			// Draw focal point crosshair reticle
			float cx=imageBounds.left+FocalPointMath.toNormalizedX(focusX)*imageBounds.width();
			float cy=imageBounds.top+FocalPointMath.toNormalizedY(focusY)*imageBounds.height();
			float radius=V.dp(18);
			float crossInner=V.dp(6);
			float crossOuter=V.dp(24);

			drawReticle(canvas, cx, cy, radius, crossInner, crossOuter, reticleShadowPaint);
			drawReticle(canvas, cx, cy, radius, crossInner, crossOuter, reticlePaint);
		}

		if(isFocused()){
			float outerInset=focusOutlinePaint.getStrokeWidth()*0.5f;
			float cornerRadius=V.dp(8);
			focusRingBounds.set(outerInset, outerInset, getWidth()-outerInset, getHeight()-outerInset);
			canvas.drawRoundRect(focusRingBounds, cornerRadius, cornerRadius, focusOutlinePaint);

			float innerInset=focusOutlinePaint.getStrokeWidth()+focusInnerOutlinePaint.getStrokeWidth()*0.5f;
			focusRingBounds.set(innerInset, innerInset, getWidth()-innerInset, getHeight()-innerInset);
			float innerCornerRadius=Math.max(0f, cornerRadius-focusOutlinePaint.getStrokeWidth());
			canvas.drawRoundRect(focusRingBounds, innerCornerRadius, innerCornerRadius, focusInnerOutlinePaint);
		}
	}

	private static void drawReticle(Canvas canvas, float cx, float cy, float radius, float inner, float outer, Paint paint){
		canvas.drawCircle(cx, cy, radius, paint);
		canvas.drawLine(cx-outer, cy, cx-inner, cy, paint);
		canvas.drawLine(cx+inner, cy, cx+outer, cy, paint);
		canvas.drawLine(cx, cy-outer, cx, cy-inner, paint);
		canvas.drawLine(cx, cy+inner, cx, cy+outer, paint);
	}
}
