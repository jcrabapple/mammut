package org.joinmastodon.android.fragments.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.TextView;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.session.AccountLocalPreferences;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.text.MammutTypeface;

import java.util.ArrayList;

import me.grishka.appkit.Nav;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import me.grishka.appkit.FragmentStackActivity;
import me.grishka.appkit.utils.V;

public class SettingsDisplayFragment extends BaseSettingsFragment<Void>{
	private ImageView themeTransitionWindowView;
	private ListItem<Void> themeItem, colorItem, typefaceItem, fediScrobbleItem;
	private CheckableListItem<Void> trueBlackModeItem, enhanceTextSizeItem;
	private CheckableListItem<Void> fabLeftItem, hideFabItem, marqueeItem, showDividersItem;
	private AccountLocalPreferences lp;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings_cat_appearance);

		AccountSession s=AccountSessionManager.get(accountID);
		lp=s.getLocalPreferences();

		List<ListItem<Void>> items=new ArrayList<>();
		items.add(new SectionHeaderListItem(R.string.settings_section_theme));
		items.add(themeItem=new ListItem<>(R.string.settings_theme, getAppearanceValue(), R.drawable.ic_dark_mode_24px, this::onAppearanceClick));
		items.add(colorItem=new ListItem<>(getString(R.string.sk_settings_color_palette), getColorPaletteValue(), R.drawable.ic_fluent_color_24_regular, this::onColorClick));
		items.add(trueBlackModeItem=new CheckableListItem<>(R.string.sk_settings_true_black, R.string.mo_setting_true_black_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.trueBlackTheme, R.drawable.ic_fluent_dark_theme_24_regular, i->onTrueBlackModeClick()));
		items.add(typefaceItem=new ListItem<>(R.string.settings_typeface, 0, R.drawable.ic_fluent_text_font_24_regular, this::onTypefaceClick));
		typefaceItem.subtitle=getTypefaceValue();
		items.add(enhanceTextSizeItem=new CheckableListItem<>(R.string.mo_settings_enhance_text_size, R.string.mo_settings_enhance_text_size_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.enhanceTextSize, R.drawable.ic_fluent_text_more_24_regular, i->onEnhanceTextSizeClick()));

		items.add(new SectionHeaderListItem(R.string.settings_section_navigation));
		items.add(fabLeftItem=new CheckableListItem<>(R.string.mo_fab_on_left, R.string.mo_fab_on_left_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.fabOnLeft, R.drawable.ic_fluent_arrow_bidirectional_left_right_24_regular, this::toggleCheckableItem));
		items.add(hideFabItem=new CheckableListItem<>(R.string.sk_settings_hide_fab, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.autoHideFab, R.drawable.ic_fluent_edit_24_regular, this::toggleCheckableItem));
		items.add(marqueeItem=new CheckableListItem<>(R.string.sk_settings_enable_marquee, R.string.mo_setting_marquee_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.toolbarMarquee, R.drawable.ic_fluent_text_more_24_regular, this::toggleCheckableItem));
		items.add(showDividersItem=new CheckableListItem<>(R.string.mo_enable_dividers, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.showDividers, R.drawable.ic_fluent_timeline_24_regular, this::toggleCheckableItem));
		items.add(fediScrobbleItem=new ListItem<>(getString(R.string.mo_settings_cat_fediscrobble), getFediScrobbleSummary(), R.drawable.ic_fluent_music_note_2_24_regular, this::onFediScrobbleClick));
		onDataLoaded(items);
	}

	@Override
	public void onShown(){
		super.onShown();
		if(fediScrobbleItem!=null){
			fediScrobbleItem.subtitle=getFediScrobbleSummary();
			rebindItem(fediScrobbleItem);
		}
	}

	private String getFediScrobbleSummary(){
		return getString(GlobalUserPreferences.fediScrobbleEnabled
				? R.string.mo_settings_fediscrobble_summary_on
				: R.string.mo_settings_fediscrobble_summary_off);
	}

	private void onFediScrobbleClick(ListItem<?> item){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		Nav.go(getActivity(), SettingsFediScrobbleFragment.class, args);
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		removeThemeTransitionView(activity);
	}

	@Override
	public void onDestroy(){
		removeThemeTransitionView(getActivity());
		super.onDestroy();
	}

	private void removeThemeTransitionView(Activity activity){
		if(themeTransitionWindowView!=null){
			WindowManager wm=activity!=null
					? activity.getSystemService(WindowManager.class)
					: MastodonApp.context.getSystemService(WindowManager.class);
			if(wm!=null){
				try{
					wm.removeView(themeTransitionWindowView);
				}catch(IllegalArgumentException ignored){}
			}
			themeTransitionWindowView=null;
		}
	}

	@Override
	protected void onHidden(){
		super.onHidden();
		GlobalUserPreferences.toolbarMarquee=marqueeItem.checked;
		GlobalUserPreferences.autoHideFab=hideFabItem.checked;
		boolean restartPlease=GlobalUserPreferences.showDividers!=showDividersItem.checked;
		GlobalUserPreferences.showDividers=showDividersItem.checked;
		// MAMMUT: the FAB side is baked into the nav overlay at inflation; a change needs a recreate
		restartPlease|=GlobalUserPreferences.fabOnLeft!=fabLeftItem.checked;
		GlobalUserPreferences.fabOnLeft=fabLeftItem.checked;
		GlobalUserPreferences.save();
		if(restartPlease)
			restartActivityToApplyNewTheme();
		E.post(new StatusDisplaySettingsChangedEvent(accountID));
	}

	// MAMMUT: phase 1 port from upstream master — activity recreation re-applies the font scale override in MainActivity.attachBaseContext
	private void onEnhanceTextSizeClick(){
		toggleCheckableItem(enhanceTextSizeItem);
		GlobalUserPreferences.enhanceTextSize=enhanceTextSizeItem.checked;
		GlobalUserPreferences.save();
		restartActivityToApplyNewTheme();
	}

	// MAMMUT: FONT-SPEC §1/§5 — the typeface picker. Each row shows the family
	// name set in that family's own face above a one-line sample of real post
	// copy; the current choice carries a check mark. A change needs an activity
	// recreation to re-inflate every view, same as the theme row.
	private void onTypefaceClick(ListItem<?> item_){
		GlobalUserPreferences.FontFamily[] values=GlobalUserPreferences.FontFamily.values();
		String sample=getString(R.string.settings_typeface_sample);
		Context ctx=getActivity();
		ListAdapter adapter=new ArrayAdapter<GlobalUserPreferences.FontFamily>(ctx, android.R.layout.simple_list_item_1, values){
			@Override
			public View getView(int position, View convertView, ViewGroup parent){
				Context c=parent.getContext();
				GlobalUserPreferences.FontFamily family=getItem(position);
				LinearLayout row=new LinearLayout(c);
				row.setOrientation(LinearLayout.HORIZONTAL);
				int hPad=V.dp(24), vPad=V.dp(12);
				row.setPadding(hPad, vPad, hPad, vPad);
				LinearLayout texts=new LinearLayout(c);
				texts.setOrientation(LinearLayout.VERTICAL);
				Typeface face=MammutTypeface.get(family, 400, false);
				TextView label=new TextView(c);
				label.setText(typefaceLabel(family));
				if(face!=null)
					label.setTypeface(face);
				label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
				texts.addView(label);
				TextView sampleView=new TextView(c);
				sampleView.setText(sample);
				if(face!=null)
					sampleView.setTypeface(face);
				sampleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
				sampleView.setSingleLine(true);
				sampleView.setEllipsize(TextUtils.TruncateAt.END);
				sampleView.setTextColor(resolveColor(c, android.R.attr.textColorSecondary));
				texts.addView(sampleView);
				row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
				if(family==GlobalUserPreferences.fontFamily){
					TextView check=new TextView(c);
					check.setText("✓");
					check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
					check.setTextColor(resolveColor(c, R.attr.colorM3Primary));
					LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
					lp.gravity=Gravity.CENTER_VERTICAL;
					lp.leftMargin=V.dp(16);
					row.addView(check, lp);
				}
				return row;
			}
		};
		new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.settings_typeface)
				.setAdapter(adapter, (dlg, which)->{
					if(values[which]!=GlobalUserPreferences.fontFamily){
						GlobalUserPreferences.fontFamily=values[which];
						GlobalUserPreferences.save();
						typefaceItem.subtitle=getTypefaceValue();
						rebindItem(typefaceItem);
						restartActivityToApplyNewTheme();
					}
					dlg.dismiss();
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private String typefaceLabel(GlobalUserPreferences.FontFamily family){
		return switch(family){
			case SYSTEM -> getString(R.string.settings_typeface_system);
			case INTER -> "Inter";
			case SOURCE_SANS -> "Source Sans 3";
			case LITERATA -> "Literata";
			case ATKINSON -> "Atkinson Hyperlegible";
		};
	}

	private String getTypefaceValue(){
		return typefaceLabel(GlobalUserPreferences.fontFamily);
	}

	private static int resolveColor(Context ctx, int attr){
		TypedValue tv=new TypedValue();
		ctx.getTheme().resolveAttribute(attr, tv, true);
		return tv.data;
	}

	private int getAppearanceValue(){
		return switch(GlobalUserPreferences.theme){
			case AUTO -> R.string.theme_auto;
			case LIGHT -> R.string.theme_light;
			case DARK -> R.string.theme_dark;
		};
	}

	private void onAppearanceClick(ListItem<?> item_){
		int selected=switch(GlobalUserPreferences.theme){
			case LIGHT -> 0;
			case DARK -> 1;
			case AUTO -> 2;
		};
		new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.settings_theme)
				.setSingleChoiceItems((String[])IntStream.of(R.string.theme_light, R.string.theme_dark, R.string.theme_auto).mapToObj(this::getString).toArray(String[]::new),
						selected, (dlg, item)->{
							GlobalUserPreferences.ThemePreference pref=switch(item){
								case 0 -> GlobalUserPreferences.ThemePreference.LIGHT;
								case 1 -> GlobalUserPreferences.ThemePreference.DARK;
								case 2 -> GlobalUserPreferences.ThemePreference.AUTO;
								default -> throw new IllegalStateException("Unexpected value: "+item);
							};
							if(pref!=GlobalUserPreferences.theme){
								GlobalUserPreferences.ThemePreference prev=GlobalUserPreferences.theme;
								GlobalUserPreferences.theme=pref;
								GlobalUserPreferences.save();
								themeItem.subtitleRes=getAppearanceValue();
								rebindItem(themeItem);
								maybeApplyNewThemeRightNow(prev);
							}
							dlg.dismiss();
						})
				.show();
	}

	// MOSHIDON:
	private void onColorClick(ListItem<?> item_){
		boolean multiple=AccountSessionManager.getInstance().getLoggedInAccounts().size() > 1;
		int indexOffset=multiple ? 1 : 0;
		int selected=lp.color==null ? 0 : lp.color.ordinal() + indexOffset;
		int[] newSelected={selected};
		List<String> items=Arrays.stream(AccountLocalPreferences.ColorPreference.values()).map(AccountLocalPreferences.ColorPreference::getName).map(this::getString).collect(Collectors.toList());
		if(multiple)
			items.add(0, getString(R.string.sk_settings_color_palette_default, items.get(GlobalUserPreferences.color.ordinal())));

		Consumer<Boolean> save=(asDefault)->{
			boolean defaultSelected=multiple && newSelected[0]==0;
			AccountLocalPreferences.ColorPreference pref=defaultSelected ? null : AccountLocalPreferences.ColorPreference.values()[newSelected[0]-indexOffset];
			if(pref!=lp.color){
				AccountLocalPreferences.ColorPreference prev=lp.color;
				lp.color=asDefault ? null : pref;
				lp.save();
				if((asDefault || !multiple) && pref!=null){
					GlobalUserPreferences.color=pref;
					GlobalUserPreferences.save();
				}
				colorItem.subtitle=getColorPaletteValue();
				rebindItem(colorItem);
				if(prev==null && pref!=null) restartActivityToApplyNewTheme();
				else maybeApplyNewThemeRightNow(null, prev, null);
			}
		};

		AlertDialog.Builder alert=new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.sk_settings_color_palette)
				.setSingleChoiceItems(items.stream().toArray(String[]::new),
						selected, (dlg, item)->newSelected[0]=item)
				.setPositiveButton(R.string.ok, (dlg, item)->save.accept(false))
				.setNegativeButton(R.string.cancel, null);
		if(multiple) alert.setNeutralButton(R.string.sk_set_as_default, (dlg, item)->save.accept(true));
		alert.show();
	}

	// MOSHIDON:
	private String getColorPaletteValue(){
		AccountLocalPreferences.ColorPreference color=AccountSessionManager.get(accountID).getLocalPreferences().color;
		return color==null
				? getString(R.string.sk_settings_color_palette_default, getString(GlobalUserPreferences.color.getName()))
				: getString(color.getName());
	}

	// MOSHIDON: may the overlords forgive my overloads
	private void maybeApplyNewThemeRightNow(GlobalUserPreferences.ThemePreference prevTheme) {
		maybeApplyNewThemeRightNow(prevTheme,null, null);
	}

	// MOSHIDON:
	private void onTrueBlackModeClick(){
		toggleCheckableItem(trueBlackModeItem);
		boolean prev=GlobalUserPreferences.trueBlackTheme;
		GlobalUserPreferences.trueBlackTheme=trueBlackModeItem.checked;
		GlobalUserPreferences.save();
		maybeApplyNewThemeRightNow(null, null, prev);
	}

	// MOSHIDON: more parameters because we need more things
	private void maybeApplyNewThemeRightNow(GlobalUserPreferences.ThemePreference prevTheme, AccountLocalPreferences.ColorPreference prevColor, Boolean prevTrueBlack){
		if(prevTheme==null) prevTheme=GlobalUserPreferences.theme;
		if(prevTrueBlack==null) prevTrueBlack=GlobalUserPreferences.trueBlackTheme;
		if(prevColor==null) prevColor=lp.getCurrentColor();

		boolean systemNight=(getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES;
		boolean isCurrentDark=prevTheme==GlobalUserPreferences.ThemePreference.DARK ||
				(prevTheme==GlobalUserPreferences.ThemePreference.AUTO && systemNight);
		boolean isNewDark=GlobalUserPreferences.theme==GlobalUserPreferences.ThemePreference.DARK ||
				(GlobalUserPreferences.theme==GlobalUserPreferences.ThemePreference.AUTO && systemNight);

		// MOSHIDON
		boolean isNewBlack=GlobalUserPreferences.trueBlackTheme;
		if(isCurrentDark!=isNewDark || prevColor!=lp.getCurrentColor() || (isNewDark && prevTrueBlack!=isNewBlack)){
			restartActivityToApplyNewTheme();
		}
	}

	private void restartActivityToApplyNewTheme(){
		// Calling activity.recreate() causes a black screen for like half a second.
		// So, let's take a screenshot and overlay it on top to create the illusion of a smoother transition.
		// As a bonus, we can fade it out to make it even smoother.
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.N && Build.VERSION.SDK_INT<Build.VERSION_CODES.S){
			View activityDecorView=getActivity().getWindow().getDecorView();
			Bitmap bitmap=Bitmap.createBitmap(activityDecorView.getWidth(), activityDecorView.getHeight(), Bitmap.Config.ARGB_8888);
			activityDecorView.draw(new Canvas(bitmap));
			themeTransitionWindowView=new ImageView(MastodonApp.context);
			themeTransitionWindowView.setImageBitmap(bitmap);
			WindowManager.LayoutParams lp=new WindowManager.LayoutParams(WindowManager.LayoutParams.TYPE_APPLICATION);
			lp.flags=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE |
					WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS;
			lp.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
			lp.systemUiVisibility|=(activityDecorView.getWindowSystemUiVisibility() & (View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR));
			lp.width=lp.height=WindowManager.LayoutParams.MATCH_PARENT;
			lp.token=getActivity().getWindow().getAttributes().token;
			lp.windowAnimations=R.style.window_fade_out;
			MastodonApp.context.getSystemService(WindowManager.class).addView(themeTransitionWindowView, lp);
		}
		getActivity().recreate();
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		((FragmentStackActivity)getActivity()).invalidateSystemBarColors(this);
	}
}
