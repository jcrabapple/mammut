package org.joinmastodon.android.fragments.settings;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.TextView;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.GlobalUserPreferences.AlternatingPostTintTone;
import org.joinmastodon.android.GlobalUserPreferences.PostDividerStyle;
import org.joinmastodon.android.GlobalUserPreferences.PostSpacing;
import org.joinmastodon.android.R;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;
import org.joinmastodon.android.model.viewmodel.SliderListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.ui.views.PostSeparationPreviewView;

import java.util.List;

import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.FragmentStackActivity;
import me.grishka.appkit.utils.MergeRecyclerAdapter;
import me.grishka.appkit.utils.SingleViewRecyclerAdapter;
import me.grishka.appkit.utils.V;

/**
 * Dedicated Accessibility settings screen covering timeline post separation
 * (dividers, spacing, alternating post backgrounds) as well as reading and motion controls.
 */
public class SettingsAccessibilityFragment extends BaseSettingsFragment<Void>{
	private PostSeparationPreviewView previewView;
	private ListItem<Void> dividersItem, spacingItem, alternatingTintToneItem;
	private SliderListItem<Void> alternatingTintOpacityItem;
	private CheckableListItem<Void> alternatingBgItem, enhanceTextSizeItem, underlinedLinksItem, reduceMotionItem, disableSwipeItem;
	private boolean pendingOpacitySave;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings_cat_accessibility);

		dividersItem=new ListItem<>(
				getString(R.string.settings_post_dividers),
				getDividerStyleLabel(getActivity(), GlobalUserPreferences.postDividerStyle),
				R.drawable.ic_fluent_border_bottom_thick_24_regular,
				this::onPostDividersClick
		);
		spacingItem=new ListItem<>(
				getString(R.string.settings_post_spacing),
				getPostSpacingLabel(getActivity(), GlobalUserPreferences.postSpacing),
				R.drawable.ic_fluent_align_space_evenly_vertical_24_regular,
				this::onPostSpacingClick
		);
		alternatingBgItem=new CheckableListItem<>(
				R.string.settings_alternating_post_backgrounds,
				R.string.settings_alternating_post_backgrounds_summary,
				CheckableListItem.Style.SWITCH,
				GlobalUserPreferences.alternatingPostBackgrounds,
				R.drawable.ic_fluent_color_background_24_regular,
				i->onAlternatingBgToggled(!alternatingBgItem.checked)
		);
		alternatingBgItem.checkedChangeListener=this::onAlternatingBgToggled;

		alternatingTintToneItem=new ListItem<>(
				getString(R.string.settings_alternating_tint_shade),
				getAlternatingTintToneLabel(getActivity(), GlobalUserPreferences.alternatingPostTintTone),
				R.drawable.ic_fluent_color_24_regular,
				this::onAlternatingTintToneClick
		);
		alternatingTintToneItem.isEnabled=GlobalUserPreferences.alternatingPostBackgrounds;

		alternatingTintOpacityItem=new SliderListItem<>(
				R.string.settings_alternating_tint_opacity,
				R.drawable.ic_fluent_transparency_square_24_regular,
				PostSeparationPolicy.MIN_ALTERNATING_TINT_OPACITY_PERCENT,
				PostSeparationPolicy.MAX_ALTERNATING_TINT_OPACITY_PERCENT,
				PostSeparationPolicy.normalizeAlternatingTintOpacity(GlobalUserPreferences.alternatingPostTintOpacity),
				v->getString(R.string.settings_alternating_tint_opacity_value, v),
				this::onAlternatingTintOpacityChanged,
				this::onAlternatingTintOpacityCommitted
		);
		alternatingTintOpacityItem.isEnabled=GlobalUserPreferences.alternatingPostBackgrounds;

		enhanceTextSizeItem=new CheckableListItem<>(
				R.string.mo_settings_enhance_text_size,
				R.string.mo_settings_enhance_text_size_summary,
				CheckableListItem.Style.SWITCH,
				GlobalUserPreferences.enhanceTextSize,
				R.drawable.ic_fluent_text_font_size_24_regular,
				i->onEnhanceTextSizeToggled(!enhanceTextSizeItem.checked)
		);
		enhanceTextSizeItem.checkedChangeListener=this::onEnhanceTextSizeToggled;

		underlinedLinksItem=new CheckableListItem<>(
				R.string.sk_settings_underlined_links,
				0,
				CheckableListItem.Style.SWITCH,
				GlobalUserPreferences.underlinedLinks,
				R.drawable.ic_fluent_text_underline_24_regular,
				i->onUnderlinedLinksToggled(!underlinedLinksItem.checked)
		);
		underlinedLinksItem.checkedChangeListener=this::onUnderlinedLinksToggled;

		reduceMotionItem=new CheckableListItem<>(
				R.string.sk_settings_reduce_motion,
				R.string.settings_reduce_motion_summary,
				CheckableListItem.Style.SWITCH,
				GlobalUserPreferences.reduceMotion,
				R.drawable.ic_animation_24px,
				i->onReduceMotionToggled(!reduceMotionItem.checked)
		);
		reduceMotionItem.checkedChangeListener=this::onReduceMotionToggled;

		disableSwipeItem=new CheckableListItem<>(
				R.string.settings_disable_tab_swipe,
				R.string.settings_disable_tab_swipe_summary,
				CheckableListItem.Style.SWITCH,
				GlobalUserPreferences.disableSwipe,
				R.drawable.ic_fluent_arrow_bidirectional_left_right_24_regular,
				i->onDisableSwipeToggled(!disableSwipeItem.checked)
		);
		disableSwipeItem.checkedChangeListener=this::onDisableSwipeToggled;

		onDataLoaded(List.of(
				new SectionHeaderListItem(R.string.settings_section_post_separation),
				dividersItem,
				spacingItem,
				alternatingBgItem,
				alternatingTintToneItem,
				alternatingTintOpacityItem,

				new SectionHeaderListItem(R.string.settings_section_reading_and_motion),
				enhanceTextSizeItem,
				underlinedLinksItem,
				reduceMotionItem,
				disableSwipeItem
		));
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	protected RecyclerView.Adapter<?> getAdapter(){
		previewView=new PostSeparationPreviewView(getActivity());
		updatePreview();

		MergeRecyclerAdapter adapter=new MergeRecyclerAdapter();
		adapter.addAdapter(new SingleViewRecyclerAdapter(previewView));
		adapter.addAdapter(super.getAdapter());
		return adapter;
	}

	@Override
	protected int indexOfItemsAdapter(){
		return 1;
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		if(getActivity() instanceof FragmentStackActivity fsa)
			fsa.invalidateSystemBarColors(this);
	}

	@Override
	protected void onShown(){
		super.onShown();
		if(getActivity()==null)
			return;
		if(dividersItem!=null){
			dividersItem.subtitle=getDividerStyleLabel(getActivity(), GlobalUserPreferences.postDividerStyle);
			rebindItem(dividersItem);
		}
		if(spacingItem!=null){
			spacingItem.subtitle=getPostSpacingLabel(getActivity(), GlobalUserPreferences.postSpacing);
			rebindItem(spacingItem);
		}
		if(alternatingBgItem!=null){
			alternatingBgItem.checked=GlobalUserPreferences.alternatingPostBackgrounds;
			rebindItem(alternatingBgItem);
		}
		if(alternatingTintToneItem!=null){
			alternatingTintToneItem.subtitle=getAlternatingTintToneLabel(getActivity(), GlobalUserPreferences.alternatingPostTintTone);
			alternatingTintToneItem.isEnabled=GlobalUserPreferences.alternatingPostBackgrounds;
			rebindItem(alternatingTintToneItem);
		}
		if(alternatingTintOpacityItem!=null){
			alternatingTintOpacityItem.value=PostSeparationPolicy.normalizeAlternatingTintOpacity(GlobalUserPreferences.alternatingPostTintOpacity);
			alternatingTintOpacityItem.isEnabled=GlobalUserPreferences.alternatingPostBackgrounds;
			rebindItem(alternatingTintOpacityItem);
		}
		if(enhanceTextSizeItem!=null){
			enhanceTextSizeItem.checked=GlobalUserPreferences.enhanceTextSize;
			rebindItem(enhanceTextSizeItem);
		}
		if(underlinedLinksItem!=null){
			underlinedLinksItem.checked=GlobalUserPreferences.underlinedLinks;
			rebindItem(underlinedLinksItem);
		}
		if(reduceMotionItem!=null){
			reduceMotionItem.checked=GlobalUserPreferences.reduceMotion;
			rebindItem(reduceMotionItem);
		}
		if(disableSwipeItem!=null){
			disableSwipeItem.checked=GlobalUserPreferences.disableSwipe;
			rebindItem(disableSwipeItem);
		}
		updatePreview();
	}

	@Override
	protected void onHidden(){
		super.onHidden();
		flushPendingOpacitySave();
	}

	@Override
	public void onDestroyView(){
		flushPendingOpacitySave();
		super.onDestroyView();
	}

	private void flushPendingOpacitySave(){
		if(pendingOpacitySave){
			pendingOpacitySave=false;
			GlobalUserPreferences.save();
			E.post(new StatusDisplaySettingsChangedEvent(accountID));
		}
	}

	private void updatePreview(){
		if(previewView!=null){
			previewView.update(
					GlobalUserPreferences.postDividerStyle,
					GlobalUserPreferences.postSpacing,
					GlobalUserPreferences.alternatingPostBackgrounds,
					GlobalUserPreferences.alternatingPostTintTone,
					GlobalUserPreferences.alternatingPostTintOpacity
			);
		}
	}

	private void onPostDividersClick(ListItem<?> item_){
		PostDividerStyle[] values=PostDividerStyle.values();
		String[] labels=new String[values.length];
		int selected=0;
		PostDividerStyle current=GlobalUserPreferences.postDividerStyle!=null
				? GlobalUserPreferences.postDividerStyle
				: PostDividerStyle.NONE;
		for(int i=0;i<values.length;i++){
			labels[i]=getDividerStyleLabel(getActivity(), values[i]);
			if(values[i]==current)
				selected=i;
		}
		new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.settings_post_dividers)
				.setSingleChoiceItems(labels, selected, (dlg, which)->{
					PostDividerStyle chosen=values[which];
					GlobalUserPreferences.postDividerStyle=chosen;
					GlobalUserPreferences.showDividers=chosen!=PostDividerStyle.NONE;
					GlobalUserPreferences.save();
					dividersItem.subtitle=getDividerStyleLabel(getActivity(), chosen);
					rebindItem(dividersItem);
					updatePreview();
					E.post(new StatusDisplaySettingsChangedEvent(accountID));
					dlg.dismiss();
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void onPostSpacingClick(ListItem<?> item_){
		PostSpacing[] values=PostSpacing.values();
		String[] labels=new String[values.length];
		int selected=0;
		PostSpacing current=GlobalUserPreferences.postSpacing!=null
				? GlobalUserPreferences.postSpacing
				: PostSpacing.DEFAULT;
		for(int i=0;i<values.length;i++){
			labels[i]=getPostSpacingLabel(getActivity(), values[i]);
			if(values[i]==current)
				selected=i;
		}
		new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.settings_post_spacing)
				.setSingleChoiceItems(labels, selected, (dlg, which)->{
					PostSpacing chosen=values[which];
					GlobalUserPreferences.postSpacing=chosen;
					GlobalUserPreferences.save();
					spacingItem.subtitle=getPostSpacingLabel(getActivity(), chosen);
					rebindItem(spacingItem);
					updatePreview();
					E.post(new StatusDisplaySettingsChangedEvent(accountID));
					dlg.dismiss();
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void onAlternatingBgToggled(boolean checked){
		alternatingBgItem.checked=checked;
		rebindItem(alternatingBgItem);
		if(alternatingTintToneItem!=null){
			alternatingTintToneItem.isEnabled=checked;
			rebindItem(alternatingTintToneItem);
		}
		if(alternatingTintOpacityItem!=null){
			alternatingTintOpacityItem.isEnabled=checked;
			rebindItem(alternatingTintOpacityItem);
		}
		GlobalUserPreferences.alternatingPostBackgrounds=checked;
		GlobalUserPreferences.save();
		updatePreview();
		E.post(new StatusDisplaySettingsChangedEvent(accountID));
	}

	private void onAlternatingTintToneClick(ListItem<?> item_){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		int onSurface=UiUtils.getThemeColor(ctx, R.attr.colorM3OnSurface);
		int primary=UiUtils.getThemeColor(ctx, R.attr.colorM3Primary);
		int secondary=UiUtils.getThemeColor(ctx, R.attr.colorM3Secondary);
		int tertiary=UiUtils.getThemeColor(ctx, R.attr.colorM3Tertiary);
		int outlineVariant=UiUtils.getThemeColor(ctx, R.attr.colorM3OutlineVariant);
		AlternatingPostTintTone current=GlobalUserPreferences.alternatingPostTintTone!=null
				? GlobalUserPreferences.alternatingPostTintTone
				: AlternatingPostTintTone.NEUTRAL;
		List<AlternatingPostTintTone> tones=PostSeparationPolicy.availableAlternatingTintTones(onSurface, primary, secondary, tertiary, current);

		ListAdapter adapter=new ArrayAdapter<AlternatingPostTintTone>(ctx, android.R.layout.simple_list_item_1, tones){
			@Override
			public View getView(int position, View convertView, ViewGroup parent){
				Context c=parent.getContext();
				AlternatingPostTintTone tone=getItem(position);
				LinearLayout row=new LinearLayout(c);
				row.setOrientation(LinearLayout.HORIZONTAL);
				row.setGravity(Gravity.CENTER_VERTICAL);
				row.setMinimumHeight(V.dp(48));
				int hPad=V.dp(24), vPad=V.dp(12);
				row.setPadding(hPad, vPad, hPad, vPad);
				boolean isSelected=tone==current;
				row.setSelected(isSelected);

				View swatch=new View(c);
				GradientDrawable swatchBg=new GradientDrawable();
				swatchBg.setShape(GradientDrawable.OVAL);
				swatchBg.setColor(PostSeparationPolicy.resolveAlternatingTintColor(tone, onSurface, primary, secondary, tertiary));
				swatchBg.setStroke(V.dp(1), outlineVariant);
				swatch.setBackground(swatchBg);
				swatch.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
				LinearLayout.LayoutParams swatchLp=new LinearLayout.LayoutParams(V.dp(24), V.dp(24));
				swatchLp.setMarginEnd(V.dp(16));
				row.addView(swatch, swatchLp);

				TextView label=new TextView(c);
				label.setText(getAlternatingTintToneLabel(c, tone));
				label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
				label.setTextColor(onSurface);
				row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

				if(isSelected){
					TextView check=new TextView(c);
					check.setText("✓");
					check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
					check.setTextColor(primary);
					check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
					LinearLayout.LayoutParams checkLp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
					checkLp.setMarginStart(V.dp(16));
					row.addView(check, checkLp);
				}
				return row;
			}
		};

		new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.settings_alternating_tint_shade)
				.setAdapter(adapter, (dlg, which)->{
					AlternatingPostTintTone chosen=tones.get(which);
					GlobalUserPreferences.alternatingPostTintTone=chosen;
					GlobalUserPreferences.save();
					alternatingTintToneItem.subtitle=getAlternatingTintToneLabel(ctx, chosen);
					rebindItem(alternatingTintToneItem);
					updatePreview();
					E.post(new StatusDisplaySettingsChangedEvent(accountID));
					dlg.dismiss();
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void onAlternatingTintOpacityChanged(int opacityPercent){
		int normalized=PostSeparationPolicy.normalizeAlternatingTintOpacity(opacityPercent);
		if(alternatingTintOpacityItem!=null)
			alternatingTintOpacityItem.value=normalized;
		GlobalUserPreferences.alternatingPostTintOpacity=normalized;
		pendingOpacitySave=true;
		updatePreview();
	}

	private void onAlternatingTintOpacityCommitted(int opacityPercent){
		int normalized=PostSeparationPolicy.normalizeAlternatingTintOpacity(opacityPercent);
		if(alternatingTintOpacityItem!=null)
			alternatingTintOpacityItem.value=normalized;
		GlobalUserPreferences.alternatingPostTintOpacity=normalized;
		pendingOpacitySave=false;
		GlobalUserPreferences.save();
		updatePreview();
		E.post(new StatusDisplaySettingsChangedEvent(accountID));
	}

	private void onEnhanceTextSizeToggled(boolean checked){
		enhanceTextSizeItem.checked=checked;
		rebindItem(enhanceTextSizeItem);
		GlobalUserPreferences.enhanceTextSize=checked;
		GlobalUserPreferences.save();
		restartActivityToApplyNewTheme();
	}

	private void onUnderlinedLinksToggled(boolean checked){
		underlinedLinksItem.checked=checked;
		rebindItem(underlinedLinksItem);
		GlobalUserPreferences.underlinedLinks=checked;
		GlobalUserPreferences.save();
		E.post(new StatusDisplaySettingsChangedEvent(accountID));
	}

	private void onReduceMotionToggled(boolean checked){
		reduceMotionItem.checked=checked;
		rebindItem(reduceMotionItem);
		GlobalUserPreferences.reduceMotion=checked;
		GlobalUserPreferences.save();
	}

	private void onDisableSwipeToggled(boolean checked){
		disableSwipeItem.checked=checked;
		rebindItem(disableSwipeItem);
		GlobalUserPreferences.disableSwipe=checked;
		GlobalUserPreferences.save();
		E.post(new StatusDisplaySettingsChangedEvent(accountID));
	}

	public static String getDividerStyleLabel(Context ctx, PostDividerStyle style){
		PostDividerStyle resolved=style!=null ? style : PostDividerStyle.NONE;
		return ctx.getString(switch(resolved){
			case NONE -> R.string.settings_post_divider_none;
			case SUBTLE -> R.string.settings_post_divider_subtle;
			case HIGH_CONTRAST -> R.string.settings_post_divider_high_contrast;
			case BAND -> R.string.settings_post_divider_band;
		});
	}

	public static String getPostSpacingLabel(Context ctx, PostSpacing spacing){
		PostSpacing resolved=spacing!=null ? spacing : PostSpacing.DEFAULT;
		return ctx.getString(switch(resolved){
			case DEFAULT -> R.string.settings_post_spacing_default;
			case COMFORTABLE -> R.string.settings_post_spacing_comfortable;
			case SPACIOUS -> R.string.settings_post_spacing_spacious;
		});
	}

	public static String getAlternatingTintToneLabel(Context ctx, AlternatingPostTintTone tone){
		AlternatingPostTintTone resolved=tone!=null ? tone : AlternatingPostTintTone.NEUTRAL;
		return ctx.getString(switch(resolved){
			case NEUTRAL -> R.string.settings_alternating_tint_shade_neutral;
			case ACCENT -> R.string.settings_alternating_tint_shade_accent;
			case SECONDARY -> R.string.settings_alternating_tint_shade_secondary;
			case TERTIARY -> R.string.settings_alternating_tint_shade_tertiary;
		});
	}

	public static String formatSeparationSummary(Context ctx){
		String dividerLabel=getDividerStyleLabel(ctx, GlobalUserPreferences.postDividerStyle);
		String spacingLabel=getPostSpacingLabel(ctx, GlobalUserPreferences.postSpacing);
		if(GlobalUserPreferences.alternatingPostBackgrounds){
			String toneLabel=getAlternatingTintToneLabel(ctx, GlobalUserPreferences.alternatingPostTintTone);
			int opacity=PostSeparationPolicy.normalizeAlternatingTintOpacity(GlobalUserPreferences.alternatingPostTintOpacity);
			return ctx.getString(
					R.string.settings_post_separation_summary_tinted,
					dividerLabel,
					spacingLabel,
					toneLabel,
					opacity
			);
		}
		return ctx.getString(R.string.settings_post_separation_summary_short, dividerLabel, spacingLabel);
	}
}
