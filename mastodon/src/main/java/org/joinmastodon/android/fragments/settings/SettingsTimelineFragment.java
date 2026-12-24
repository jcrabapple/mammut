package org.joinmastodon.android.fragments.settings;

import android.os.Bundle;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;

import java.util.List;

import me.grishka.appkit.Nav;

/**
 * MAMMUT: App-wide timeline reading, post layout, live-update, and pronoun display settings.
 */
public class SettingsTimelineFragment extends BaseSettingsFragment<Void>{
	private CheckableListItem<Void> fullWidthPostsItem, collapsePostsItem, showCWsItem, underlinedLinksItem,
			likeIconItem, spectatorModeItem, interactionCountsItem, emojiInNamesItem;
	private CheckableListItem<Void> loadNewPostsItem, seeNewPostsBtnItem;
	private CheckableListItem<Void> pronounsTimelinesItem, pronounsThreadsItem, pronounsUserListingsItem;
	private ListItem<Void> topLinksShortcutItem;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings_cat_timeline);

		loadNewPostsItem=new CheckableListItem<>(R.string.sk_settings_load_new_posts, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.loadNewPosts, R.drawable.ic_fluent_arrow_sync_24_regular, i->onLoadNewPostsClick());
		seeNewPostsBtnItem=new CheckableListItem<>(R.string.sk_settings_see_new_posts_button, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.showNewPostsButton, R.drawable.ic_fluent_arrow_up_24_regular, this::toggleCheckableItem);
		seeNewPostsBtnItem.isEnabled=GlobalUserPreferences.loadNewPosts;
		loadNewPostsItem.checkedChangeListener=checked->{
			loadNewPostsItem.checked=checked;
			seeNewPostsBtnItem.checked=checked;
			seeNewPostsBtnItem.isEnabled=checked;
			rebindItem(seeNewPostsBtnItem);
		};

		onDataLoaded(List.of(
				new SectionHeaderListItem(R.string.settings_section_post_display),
				fullWidthPostsItem=new CheckableListItem<>(R.string.mo_full_width_posts, R.string.mo_full_width_posts_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.fullWidthPosts, R.drawable.ic_fluent_arrow_maximize_24_regular, this::toggleCheckableItem),
				collapsePostsItem=new CheckableListItem<>(R.string.sk_settings_collapse_long_posts, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.collapseLongPosts, R.drawable.ic_fluent_chevron_down_24_regular, this::toggleCheckableItem),
				showCWsItem=new CheckableListItem<>(R.string.settings_show_cws, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.showCWs, R.drawable.ic_warning_24px, this::toggleCheckableItem),
				underlinedLinksItem=new CheckableListItem<>(R.string.sk_settings_underlined_links, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.underlinedLinks, R.drawable.ic_fluent_text_underline_24_regular, this::toggleCheckableItem),
				likeIconItem=new CheckableListItem<>(R.string.sk_settings_like_icon, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.likeIcon, R.drawable.ic_fluent_heart_24_regular, this::toggleCheckableItem),
				spectatorModeItem=new CheckableListItem<>(R.string.sk_settings_hide_interaction, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.spectatorMode, R.drawable.ic_fluent_star_off_24_regular, this::toggleCheckableItem),
				interactionCountsItem=new CheckableListItem<>(R.string.settings_show_interaction_counts, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.showInteractionCounts, R.drawable.ic_social_leaderboard_24px, this::toggleCheckableItem),
				emojiInNamesItem=new CheckableListItem<>(R.string.settings_show_emoji_in_names, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.customEmojiInNames, R.drawable.ic_emoticon_24px, this::toggleCheckableItem),

				new SectionHeaderListItem(R.string.settings_section_live_updates),
				loadNewPostsItem,
				seeNewPostsBtnItem,

				new SectionHeaderListItem(R.string.settings_timeline_section_reading),
				topLinksShortcutItem=new ListItem<>(getString(R.string.settings_top_links_enable), formatTopLinksStatus(), R.drawable.ic_fluent_news_24_regular, this::onTopLinksShortcutClick),

				new SectionHeaderListItem(R.string.settings_section_pronouns),
				pronounsTimelinesItem=new CheckableListItem<>(R.string.sk_settings_display_pronouns_in_timelines, 0, CheckableListItem.Style.CHECKBOX, GlobalUserPreferences.displayPronounsInTimelines, 0, this::toggleCheckableItem),
				pronounsThreadsItem=new CheckableListItem<>(R.string.sk_settings_display_pronouns_in_threads, 0, CheckableListItem.Style.CHECKBOX, GlobalUserPreferences.displayPronounsInThreads, 0, this::toggleCheckableItem),
				pronounsUserListingsItem=new CheckableListItem<>(R.string.sk_settings_display_pronouns_in_user_listings, 0, CheckableListItem.Style.CHECKBOX, GlobalUserPreferences.displayPronounsInUserListings, 0, this::toggleCheckableItem)
		));
	}

	@Override
	protected void doLoadData(int offset, int count){}

	private void onLoadNewPostsClick(){
		toggleCheckableItem(loadNewPostsItem);
		seeNewPostsBtnItem.checked=loadNewPostsItem.checked;
		seeNewPostsBtnItem.isEnabled=loadNewPostsItem.checked;
		rebindItem(seeNewPostsBtnItem);
	}

	private String formatTopLinksStatus(){
		if(!GlobalUserPreferences.topLinksEnabled)
			return getString(R.string.settings_top_links_status_off);
		return getString(R.string.settings_top_links_status_on, GlobalUserPreferences.normalizeTopLinksWindowHours(GlobalUserPreferences.topLinksWindowHours));
	}

	private void onTopLinksShortcutClick(ListItem<?> item){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		Nav.go(getActivity(), SettingsLinksFragment.class, args);
	}

	@Override
	protected void onShown(){
		super.onShown();
		if(underlinedLinksItem!=null){
			underlinedLinksItem.checked=GlobalUserPreferences.underlinedLinks;
			rebindItem(underlinedLinksItem);
		}
		if(topLinksShortcutItem!=null){
			topLinksShortcutItem.subtitle=formatTopLinksStatus();
			rebindItem(topLinksShortcutItem);
		}
	}

	@Override
	protected void onHidden(){
		super.onHidden();
		GlobalUserPreferences.fullWidthPosts=fullWidthPostsItem.checked;
		GlobalUserPreferences.collapseLongPosts=collapsePostsItem.checked;
		GlobalUserPreferences.showCWs=showCWsItem.checked;
		GlobalUserPreferences.underlinedLinks=underlinedLinksItem.checked;
		GlobalUserPreferences.likeIcon=likeIconItem.checked;
		GlobalUserPreferences.spectatorMode=spectatorModeItem.checked;
		GlobalUserPreferences.showInteractionCounts=interactionCountsItem.checked;
		GlobalUserPreferences.customEmojiInNames=emojiInNamesItem.checked;
		GlobalUserPreferences.loadNewPosts=loadNewPostsItem.checked;
		GlobalUserPreferences.showNewPostsButton=seeNewPostsBtnItem.checked;
		GlobalUserPreferences.displayPronounsInTimelines=pronounsTimelinesItem.checked;
		GlobalUserPreferences.displayPronounsInThreads=pronounsThreadsItem.checked;
		GlobalUserPreferences.displayPronounsInUserListings=pronounsUserListingsItem.checked;
		GlobalUserPreferences.save();
		E.post(new StatusDisplaySettingsChangedEvent(accountID));
	}
}
