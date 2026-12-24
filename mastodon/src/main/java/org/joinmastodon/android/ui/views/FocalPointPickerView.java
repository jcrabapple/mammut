package org.joinmastodon.android.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewParent;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.joinmastodon.android.ui.utils.FocalPointMath;

import me.grishka.appkit.utils.V;

/**
 * Interactive full-image view for choosing a Mastodon focal point via tap or drag,
 * displaying a live 16:9 crop preview frame and a crosshair reticle.
 */
public class FocalPointPickerView extends ImageView{
	private float focusX=0f;
	private float focusY=0f;

	private final RectF imageBounds=new RectF();
	private final Paint scrimPaint=new Paint();
	private final Paint framePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint reticleShadowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint reticlePaint=new Paint(Paint.ANTI_ALIAS_FLAG);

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
	}

	public void setFocalPoint(@Nullable PointF focus){
		if(focus==null || !FocalPointMath.isValidCoordinate(focus.x, focus.y)){
			focusX=0f;
			focusY=0f;
		}else{
			focusX=FocalPointMath.normalizeZero(FocalPointMath.clamp(focus.x, -1f, 1f));
			focusY=FocalPointMath.normalizeZero(FocalPointMath.clamp(focus.y, -1f, 1f));
		}
		invalidate();
	}

	@NonNull
	public PointF getFocalPoint(){
		return new PointF(focusX, focusY);
	}

	public void resetFocalPoint(){
		focusX=0f;
		focusY=0f;
		invalidate();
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
				updateFocusFromTouch(event.getX(), event.getY());
				return true;
			}
			case MotionEvent.ACTION_UP -> {
				ViewParent parent=getParent();
				if(parent!=null)
					parent.requestDisallowInterceptTouchEvent(false);
				updateFocusFromTouch(event.getX(), event.getY());
				performClick();
				return true;
			}
			case MotionEvent.ACTION_CANCEL -> {
				ViewParent parent=getParent();
				if(parent!=null)
					parent.requestDisallowInterceptTouchEvent(false);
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
		if(!computeDisplayedImageBounds(imageBounds))
			return;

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

	private static void drawReticle(Canvas canvas, float cx, float cy, float radius, float inner, float outer, Paint paint){
		canvas.drawCircle(cx, cy, radius, paint);
		canvas.drawLine(cx-outer, cy, cx-inner, cy, paint);
		canvas.drawLine(cx+inner, cy, cx+outer, cy, paint);
		canvas.drawLine(cx, cy-outer, cx, cy-inner, paint);
		canvas.drawLine(cx, cy+inner, cx, cy+outer, paint);
	}
}
