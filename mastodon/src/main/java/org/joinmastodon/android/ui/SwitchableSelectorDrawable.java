package org.joinmastodon.android.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.StateSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * MAMMUT: wraps the rectangular and rounded timeline selectors behind a single Drawable
 * installed once on UsableRecyclerView.
 *
 * UsableRecyclerView.setSelector(Drawable) unconditionally forces PRESSED_ENABLED_STATE_SET
 * whenever highlightedView != null, and endClick() never clears highlightedView. Calling
 * setSelector() from SelectorBoundsProvider.getSelectorBounds() (invoked on every dispatchDraw)
 * therefore trapped a translucent white ripple overlay over timeline/notification items whenever
 * the selector type switched or a fragment hid mid-ripple. Swapping delegates inside one wrapper
 * avoids re-entering setSelector() and lets callers clear frozen ripples deterministically.
 */
public class SwitchableSelectorDrawable extends Drawable implements Drawable.Callback{
	@Nullable
	private final Drawable defaultSelector;
	@Nullable
	private final Drawable roundedSelector;
	private boolean useRounded;
	private int[] currentState=StateSet.NOTHING;
	private float hotspotX;
	private float hotspotY;
	private boolean hasHotspot;

	public SwitchableSelectorDrawable(@Nullable Drawable defaultSelector, @Nullable Drawable roundedSelector){
		this.defaultSelector=defaultSelector;
		this.roundedSelector=roundedSelector;
		if(this.defaultSelector!=null)
			this.defaultSelector.setCallback(this);
		if(this.roundedSelector!=null)
			this.roundedSelector.setCallback(this);
	}

	@Nullable
	private Drawable active(){
		return useRounded ? roundedSelector : defaultSelector;
	}

	public boolean isUsingRounded(){
		return useRounded;
	}

	public void setUseRounded(boolean rounded){
		if(this.useRounded==rounded)
			return;
		Drawable previous=active();
		if(previous!=null){
			previous.setState(StateSet.NOTHING);
			previous.jumpToCurrentState();
		}
		this.useRounded=rounded;
		Drawable next=active();
		if(next!=null){
			next.setBounds(getBounds());
			if(hasHotspot)
				next.setHotspot(hotspotX, hotspotY);
			if(isPressedState(currentState)){
				next.setState(currentState);
			}else{
				next.setState(StateSet.NOTHING);
				next.jumpToCurrentState();
			}
		}
	}

	/**
	 * Immediately clears any active or mid-fade pressed ripple on both delegates.
	 */
	public void clearHighlight(){
		currentState=StateSet.NOTHING;
		resetDelegate(defaultSelector);
		resetDelegate(roundedSelector);
		invalidateSelf();
	}

	private static void resetDelegate(@Nullable Drawable d){
		if(d==null)
			return;
		d.setState(StateSet.NOTHING);
		d.jumpToCurrentState();
	}

	/**
	 * Pure state-set check (unit-testable on the JVM).
	 */
	public static boolean isPressedState(@Nullable int[] stateSet){
		if(stateSet==null)
			return false;
		for(int s:stateSet){
			if(s==android.R.attr.state_pressed)
				return true;
		}
		return false;
	}

	@Override
	public void draw(@NonNull Canvas canvas){
		Drawable d=active();
		if(d!=null)
			d.draw(canvas);
	}

	@Override
	protected void onBoundsChange(@NonNull Rect bounds){
		super.onBoundsChange(bounds);
		if(defaultSelector!=null)
			defaultSelector.setBounds(bounds);
		if(roundedSelector!=null)
			roundedSelector.setBounds(bounds);
	}

	@Override
	public boolean isStateful(){
		return (defaultSelector!=null && defaultSelector.isStateful())
				|| (roundedSelector!=null && roundedSelector.isStateful());
	}

	@Override
	protected boolean onStateChange(@NonNull int[] state){
		currentState=state.clone();
		Drawable d=active();
		boolean changed=d!=null && d.setState(currentState);
		if(!isPressedState(currentState)){
			Drawable inactive=useRounded ? defaultSelector : roundedSelector;
			if(inactive!=null)
				inactive.setState(StateSet.NOTHING);
		}
		return changed;
	}

	@Override
	public void setHotspot(float x, float y){
		hotspotX=x;
		hotspotY=y;
		hasHotspot=true;
		Drawable d=active();
		if(d!=null)
			d.setHotspot(x, y);
	}

	@Override
	public void setHotspotBounds(int left, int top, int right, int bottom){
		if(defaultSelector!=null)
			defaultSelector.setHotspotBounds(left, top, right, bottom);
		if(roundedSelector!=null)
			roundedSelector.setHotspotBounds(left, top, right, bottom);
	}

	@Override
	public void setAlpha(int alpha){
		if(defaultSelector!=null)
			defaultSelector.setAlpha(alpha);
		if(roundedSelector!=null)
			roundedSelector.setAlpha(alpha);
	}

	@Override
	public void setColorFilter(@Nullable ColorFilter colorFilter){
		if(defaultSelector!=null)
			defaultSelector.setColorFilter(colorFilter);
		if(roundedSelector!=null)
			roundedSelector.setColorFilter(colorFilter);
	}

	@SuppressWarnings("deprecation")
	@Override
	public int getOpacity(){
		Drawable d=active();
		return d!=null ? d.getOpacity() : PixelFormat.TRANSLUCENT;
	}

	@Override
	public void jumpToCurrentState(){
		super.jumpToCurrentState();
		if(defaultSelector!=null)
			defaultSelector.jumpToCurrentState();
		if(roundedSelector!=null)
			roundedSelector.jumpToCurrentState();
	}

	@Override
	public boolean setVisible(boolean visible, boolean restart){
		boolean changed=super.setVisible(visible, restart);
		if(!visible)
			clearHighlight();
		if(defaultSelector!=null)
			defaultSelector.setVisible(visible, restart);
		if(roundedSelector!=null)
			roundedSelector.setVisible(visible, restart);
		return changed;
	}

	@Override
	public void invalidateDrawable(@NonNull Drawable who){
		if(who==active())
			invalidateSelf();
	}

	@Override
	public void scheduleDrawable(@NonNull Drawable who, @NonNull Runnable what, long when){
		scheduleSelf(what, when);
	}

	@Override
	public void unscheduleDrawable(@NonNull Drawable who, @NonNull Runnable what){
		unscheduleSelf(what);
	}
}
