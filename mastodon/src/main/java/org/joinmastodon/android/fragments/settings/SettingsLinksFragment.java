package org.joinmastodon.android.fragments.settings;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.GlobalUserPreferences.ReadLaterService;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.ReadLaterClient;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.ReadLaterActions;
import org.joinmastodon.android.utils.PackageManagerCompat;

import java.util.List;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import me.grishka.appkit.Nav;
import okhttp3.HttpUrl;

/**
 * MAMMUT: App-wide link handling settings (browser selection, tracking-parameter stripping,
 * and opt-in client-side Top Links in Home digest configuration).
 */
public class SettingsLinksFragment extends BaseSettingsFragment<Void>{
	private static final int[] WINDOW_HOURS_OPTIONS={12, 24, 48};

	private ListItem<Void> customTabsItem;
	private CheckableListItem<Void> removeTrackingParamsItem;
	private CheckableListItem<Void> topLinksEnabledItem;
	private ListItem<Void> topLinksWindowItem;
	private CheckableListItem<Void> topLinksIncludeBoostsItem;
	private CheckableListItem<Void> topLinksMultiOnlyItem;
	private ListItem<Void> readLaterItem;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings_cat_links);

		customTabsItem=new ListItem<>(R.string.settings_custom_tabs, GlobalUserPreferences.useCustomTabs ? R.string.in_app_browser : R.string.system_browser, R.drawable.ic_open_in_browser_24px, this::onCustomTabsClick);
		removeTrackingParamsItem=new CheckableListItem<>(R.string.mo_settings_remove_tracking_params, R.string.mo_settings_remove_tracking_params_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.removeTrackingParams, R.drawable.ic_fluent_eye_tracking_off_24_filled, this::onSimpleToggle);
		removeTrackingParamsItem.checkedChangeListener=checked->{
			removeTrackingParamsItem.checked=checked;
			persistToggles();
		};

		topLinksEnabledItem=new CheckableListItem<>(R.string.settings_top_links_enable, R.string.settings_top_links_enable_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.topLinksEnabled, R.drawable.ic_fluent_news_24_regular, this::onTopLinksMasterToggle);
		topLinksEnabledItem.checkedChangeListener=checked->{
			topLinksEnabledItem.checked=checked;
			updateTopLinksChildrenEnabled();
			rebindTopLinksChildren();
			persistToggles();
		};

		topLinksWindowItem=new ListItem<>(getString(R.string.settings_top_links_window), formatWindowSubtitle(GlobalUserPreferences.topLinksWindowHours), R.drawable.ic_fluent_clock_24_regular, this::onTopLinksWindowClick);

		topLinksIncludeBoostsItem=new CheckableListItem<>(R.string.settings_top_links_include_boosts, R.string.settings_top_links_include_boosts_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.topLinksIncludeBoosts, R.drawable.ic_fluent_arrow_repeat_all_24_regular, this::onSimpleToggle);
		topLinksIncludeBoostsItem.checkedChangeListener=checked->{
			topLinksIncludeBoostsItem.checked=checked;
			persistToggles();
		};

		topLinksMultiOnlyItem=new CheckableListItem<>(R.string.settings_top_links_multi_only, R.string.settings_top_links_multi_only_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.topLinksMultiSharerOnly, R.drawable.ic_fluent_people_24_regular, this::onSimpleToggle);
		topLinksMultiOnlyItem.checkedChangeListener=checked->{
			topLinksMultiOnlyItem.checked=checked;
			persistToggles();
		};

		readLaterItem=new ListItem<>(
				getString(R.string.settings_read_later_row),
				formatReadLaterSubtitle(),
				R.drawable.ic_fluent_reading_list_add_24_regular,
				this::onReadLaterClick);

		updateTopLinksChildrenEnabled();

		onDataLoaded(List.of(
				new SectionHeaderListItem(R.string.settings_links_section_opening),
				customTabsItem,
				removeTrackingParamsItem,

				new SectionHeaderListItem(R.string.settings_links_section_top_links),
				topLinksEnabledItem,
				topLinksWindowItem,
				topLinksIncludeBoostsItem,
				topLinksMultiOnlyItem,

				new SectionHeaderListItem(R.string.settings_links_section_read_later),
				readLaterItem
		));
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	protected void onShown(){
		super.onShown();
		if(readLaterItem!=null){
			readLaterItem.subtitle=formatReadLaterSubtitle();
			rebindItem(readLaterItem);
		}
	}

	private String formatReadLaterSubtitle(){
		ReadLaterService svc=GlobalUserPreferences.readLaterService==null
				? ReadLaterService.OFF
				: GlobalUserPreferences.readLaterService;
		if(svc==ReadLaterService.OFF)
			return getString(R.string.settings_read_later_service_off);
		String name=ReadLaterActions.serviceDisplayName(getActivity(), svc);
		if(!ReadLaterClient.isConfigured())
			return getString(R.string.settings_read_later_summary_needs_setup, name);
		if(svc!=ReadLaterService.RAINDROP && svc!=ReadLaterService.READWISE){
			HttpUrl parsed=HttpUrl.parse(GlobalUserPreferences.readLaterServerUrl);
			if(parsed!=null && !parsed.host().isEmpty())
				return getString(R.string.settings_read_later_summary_host, name, parsed.host());
		}
		return name;
	}

	private void onReadLaterClick(ListItem<?> item){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		Nav.go(getActivity(), SettingsReadLaterFragment.class, args);
	}

	private String formatWindowSubtitle(int hours){
		int normalized=GlobalUserPreferences.normalizeTopLinksWindowHours(hours);
		return getString(R.string.settings_top_links_window_hours, normalized);
	}

	private void onSimpleToggle(ListItem<?> item){
		toggleCheckableItem(item);
		persistToggles();
	}

	private void onTopLinksMasterToggle(ListItem<?> item){
		toggleCheckableItem(item);
		updateTopLinksChildrenEnabled();
		rebindTopLinksChildren();
		persistToggles();
	}

	private void updateTopLinksChildrenEnabled(){
		boolean enabled=topLinksEnabledItem.checked;
		topLinksWindowItem.isEnabled=enabled;
		topLinksIncludeBoostsItem.isEnabled=enabled;
		topLinksMultiOnlyItem.isEnabled=enabled;
	}

	private void rebindTopLinksChildren(){
		rebindItem(topLinksWindowItem);
		rebindItem(topLinksIncludeBoostsItem);
		rebindItem(topLinksMultiOnlyItem);
	}

	private void onTopLinksWindowClick(ListItem<?> item){
		if(getActivity()==null)
			return;
		int currentHours=GlobalUserPreferences.normalizeTopLinksWindowHours(GlobalUserPreferences.topLinksWindowHours);
		int selectedIndex=1;
		CharSequence[] labels=new CharSequence[WINDOW_HOURS_OPTIONS.length];
		for(int i=0;i<WINDOW_HOURS_OPTIONS.length;i++){
			labels[i]=getString(R.string.settings_top_links_window_hours, WINDOW_HOURS_OPTIONS[i]);
			if(WINDOW_HOURS_OPTIONS[i]==currentHours)
				selectedIndex=i;
		}
		new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.settings_top_links_window)
				.setSingleChoiceItems(labels, selectedIndex, (dlg, which)->{
					GlobalUserPreferences.topLinksWindowHours=WINDOW_HOURS_OPTIONS[which];
					GlobalUserPreferences.save();
					topLinksWindowItem.subtitle=formatWindowSubtitle(GlobalUserPreferences.topLinksWindowHours);
					rebindItem(topLinksWindowItem);
					dlg.dismiss();
				})
				.show();
	}

	private void onCustomTabsClick(ListItem<?> item){
		Intent intent=new Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com"));
		ResolveInfo info=PackageManagerCompat.resolveActivity(getActivity().getPackageManager(), intent, PackageManager.MATCH_DEFAULT_ONLY);
		final String browserName;
		if(info==null){
			browserName="??";
		}else{
			browserName=info.loadLabel(getActivity().getPackageManager()).toString();
		}
		ArrayAdapter<CharSequence> adapter=new ArrayAdapter<>(getActivity(), R.layout.item_alert_single_choice_2lines_but_different, R.id.text,
				new String[]{getString(R.string.in_app_browser), getString(R.string.system_browser)}){
			@Override
			public boolean hasStableIds(){
				return true;
			}

			@NonNull
			@Override
			public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent){
				View view=super.getView(position, convertView, parent);
				TextView subtitle=view.findViewById(R.id.subtitle);
				if(position==0){
					subtitle.setVisibility(View.GONE);
				}else{
					subtitle.setVisibility(View.VISIBLE);
					subtitle.setText(browserName);
				}
				return view;
			}
		};
		new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.settings_custom_tabs)
				.setSingleChoiceItems(adapter, GlobalUserPreferences.useCustomTabs ? 0 : 1, (dlg, which)->{
					GlobalUserPreferences.useCustomTabs=which==0;
					GlobalUserPreferences.save();
					customTabsItem.subtitleRes=GlobalUserPreferences.useCustomTabs ? R.string.in_app_browser : R.string.system_browser;
					rebindItem(customTabsItem);
					dlg.dismiss();
				})
				.show();
	}

	private void persistToggles(){
		GlobalUserPreferences.removeTrackingParams=removeTrackingParamsItem.checked;
		GlobalUserPreferences.topLinksEnabled=topLinksEnabledItem.checked;
		GlobalUserPreferences.topLinksIncludeBoosts=topLinksIncludeBoostsItem.checked;
		GlobalUserPreferences.topLinksMultiSharerOnly=topLinksMultiOnlyItem.checked;
		GlobalUserPreferences.save();
	}

	@Override
	protected void onHidden(){
		super.onHidden();
		persistToggles();
	}
}
