package org.joinmastodon.android.ui.views;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.joinmastodon.android.ui.utils.FocalPointMath;

/**
 * {@link ImageView} that crops its drawable around a Mastodon focal point
 * ({@code x} in {@code [-1, 1]} left-to-right, {@code y} in {@code [-1, 1]} bottom-to-top)
 * using a clamped {@link ScaleType#MATRIX}, falling back to {@link ScaleType#CENTER_CROP}
 * when no custom focal point is set.
 */
public class FocalPointImageView extends ImageView{
	@Nullable
	private PointF focalPoint;
	private final Matrix cropMatrix=new Matrix();
	private int lastDrawableWidth;
	private int lastDrawableHeight;

	public FocalPointImageView(Context context){
		super(context);
	}

	public FocalPointImageView(Context context, @Nullable AttributeSet attrs){
		super(context, attrs);
	}

	public FocalPointImageView(Context context, @Nullable AttributeSet attrs, int defStyleAttr){
		super(context, attrs, defStyleAttr);
	}

	public void setFocalPoint(@Nullable PointF focus){
		if(focus==null || FocalPointMath.isDefaultFocus(focus.x, focus.y)){
			this.focalPoint=null;
		}else{
			this.focalPoint=new PointF(
					FocalPointMath.clamp(focus.x, -1f, 1f),
					FocalPointMath.clamp(focus.y, -1f, 1f)
			);
		}
		updateCropMatrix();
	}

	public void setFocalPoint(float x, float y){
		if(FocalPointMath.isDefaultFocus(x, y)){
			this.focalPoint=null;
		}else{
			this.focalPoint=new PointF(
					FocalPointMath.clamp(x, -1f, 1f),
					FocalPointMath.clamp(y, -1f, 1f)
			);
		}
		updateCropMatrix();
	}

	@Nullable
	public PointF getFocalPoint(){
		return focalPoint!=null ? new PointF(focalPoint.x, focalPoint.y) : null;
	}

	public void updateCropMatrix(){
		Drawable drawable=getDrawable();
		int dw=drawable!=null ? drawable.getIntrinsicWidth() : 0;
		int dh=drawable!=null ? drawable.getIntrinsicHeight() : 0;
		lastDrawableWidth=dw;
		lastDrawableHeight=dh;

		if(focalPoint==null){
			if(getScaleType()!=ScaleType.CENTER_CROP)
				setScaleType(ScaleType.CENTER_CROP);
			return;
		}

		int vw=getWidth()-getPaddingLeft()-getPaddingRight();
		int vh=getHeight()-getPaddingTop()-getPaddingBottom();
		if(drawable==null || vw<=0 || vh<=0 || dw<=0 || dh<=0){
			if(getScaleType()!=ScaleType.CENTER_CROP)
				setScaleType(ScaleType.CENTER_CROP);
			return;
		}

		FocalPointMath.CropTransform transform=FocalPointMath.computeCropTransform(vw, vh, dw, dh, focalPoint.x, focalPoint.y);
		if(transform==null){
			if(getScaleType()!=ScaleType.CENTER_CROP)
				setScaleType(ScaleType.CENTER_CROP);
			return;
		}

		if(getScaleType()!=ScaleType.MATRIX)
			setScaleType(ScaleType.MATRIX);
		drawable.setBounds(0, 0, dw, dh);
		cropMatrix.reset();
		cropMatrix.setScale(transform.scale, transform.scale);
		cropMatrix.postTranslate(transform.dx, transform.dy);
		setImageMatrix(cropMatrix);
	}

	@Override
	protected boolean setFrame(int l, int t, int r, int b){
		boolean changed=super.setFrame(l, t, r, b);
		updateCropMatrix();
		return changed;
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh){
		super.onSizeChanged(w, h, oldw, oldh);
		updateCropMatrix();
	}

	@Override
	public void setImageDrawable(@Nullable Drawable drawable){
		super.setImageDrawable(drawable);
		updateCropMatrix();
	}

	@Override
	public void setImageBitmap(Bitmap bm){
		super.setImageBitmap(bm);
		updateCropMatrix();
	}

	@Override
	public void setImageResource(int resId){
		super.setImageResource(resId);
		updateCropMatrix();
	}

	@Override
	public void invalidateDrawable(@NonNull Drawable dr){
		super.invalidateDrawable(dr);
		if(dr==getDrawable() && focalPoint!=null){
			int dw=dr.getIntrinsicWidth();
			int dh=dr.getIntrinsicHeight();
			if(dw!=lastDrawableWidth || dh!=lastDrawableHeight){
				updateCropMatrix();
			}
		}
	}
}
