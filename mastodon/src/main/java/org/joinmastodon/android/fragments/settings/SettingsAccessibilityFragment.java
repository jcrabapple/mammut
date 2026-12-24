package org.joinmastodon.android.fragments.settings;

import android.content.Context;
import android.os.Bundle;
import android.view.View;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.GlobalUserPreferences.PostDividerStyle;
import org.joinmastodon.android.GlobalUserPreferences.PostSpacing;
import org.joinmastodon.android.R;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.views.PostSeparationPreviewView;

import java.util.List;

import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.FragmentStackActivity;
import me.grishka.appkit.utils.MergeRecyclerAdapter;
import me.grishka.appkit.utils.SingleViewRecyclerAdapter;

/**
 * Dedicated Accessibility settings screen covering timeline post separation
 * (dividers, spacing, alternating post backgrounds) as well as reading and motion controls.
 */
public class SettingsAccessibilityFragment extends BaseSettingsFragment<Void>{
	private PostSeparationPreviewView previewView;
	private ListItem<Void> dividersItem, spacingItem;
	private CheckableListItem<Void> alternatingBgItem, enhanceTextSizeItem, underlinedLinksItem, reduceMotionItem, disableSwipeItem;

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

	private void updatePreview(){
		if(previewView!=null){
			previewView.update(
					GlobalUserPreferences.postDividerStyle,
					GlobalUserPreferences.postSpacing,
					GlobalUserPreferences.alternatingPostBackgrounds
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
		GlobalUserPreferences.alternatingPostBackgrounds=checked;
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

	public static String formatSeparationSummary(Context ctx){
		String dividerLabel=getDividerStyleLabel(ctx, GlobalUserPreferences.postDividerStyle);
		String spacingLabel=getPostSpacingLabel(ctx, GlobalUserPreferences.postSpacing);
		return ctx.getString(
				GlobalUserPreferences.alternatingPostBackgrounds
						? R.string.settings_post_separation_summary_tinted
						: R.string.settings_post_separation_summary_short,
				dividerLabel,
				spacingLabel
		);
	}
}
