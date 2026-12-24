package org.joinmastodon.android.fragments.settings;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.BuildConfig;
import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.AccountLoggedOutEvent;
import org.joinmastodon.android.events.SelfUpdateStateChangedEvent;
import org.joinmastodon.android.fragments.SplashFragment;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;
import org.joinmastodon.android.model.viewmodel.SettingsAccountListItem;
import org.joinmastodon.android.ui.utils.HideableSingleViewRecyclerAdapter;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.updater.GithubSelfUpdater;

import java.util.ArrayList;
import java.util.List;

import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.Nav;
import me.grishka.appkit.imageloader.requests.ImageLoaderRequest;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.MergeRecyclerAdapter;
import me.grishka.appkit.utils.V;

public class SettingsMainFragment extends BaseSettingsFragment<Object>{

	private HideableSingleViewRecyclerAdapter bannerAdapter;
	private Button updateButton1, updateButton2;
	private TextView updateText;
	private ArrayList<ListItem<?>> items=new ArrayList<>();
	private Runnable updateDownloadProgressUpdater=new Runnable(){
		@Override
		public void run(){
			if(getActivity()==null || list==null)
				return;
			GithubSelfUpdater updater=GithubSelfUpdater.getInstance();
			if(updater!=null && updater.getState()==GithubSelfUpdater.UpdateState.DOWNLOADING){
				updateButton1.setText(getString(R.string.downloading_update, Math.round(updater.getDownloadProgress()*100f)));
				list.postDelayed(this, 250);
			}
		}
	};

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings);
		items.add(new SectionHeaderListItem(R.string.settings_accounts));
		for(AccountSession session:AccountSessionManager.getInstance().getLoggedInAccounts()){
			ImageLoaderRequest req;
			if(session.self.avatar!=null)
				req=new UrlImageLoaderRequest(GlobalUserPreferences.playGifs ? session.self.avatar : session.self.avatarStatic, V.dp(50), V.dp(50));
			else
				req=null;
			items.add(new SettingsAccountListItem<>(session.getFullUsername(), null, req, this::onAccountClick, session, false));
		}

		items.addAll(List.of(
				new ListItem<>(R.string.settings_add_account, 0, R.drawable.ic_add_24px, this::onAddAccountClick),

				new SectionHeaderListItem(R.string.settings_app_settings),
				new ListItem<>(R.string.settings_cat_appearance, 0, R.drawable.ic_style_24px, this::onAppearanceClick),
				new ListItem<>(R.string.settings_cat_timeline, 0, R.drawable.ic_fluent_timeline_24_regular, this::onTimelineClick),
				new ListItem<>(R.string.settings_cat_accessibility, 0, R.drawable.ic_fluent_accessibility_24_regular, this::onAccessibilityClick),
				new ListItem<>(R.string.settings_cat_media, 0, R.drawable.ic_fluent_image_24_regular, this::onMediaClick),
				new ListItem<>(R.string.settings_cat_posting, 0, R.drawable.ic_edit_square_24px, this::onPostingClick),
				new ListItem<>(R.string.settings_cat_translation, 0, R.drawable.ic_fluent_translate_24_regular, this::onTranslationClick),
				new ListItem<>(R.string.mo_settings_cat_fediscrobble, 0, R.drawable.ic_fluent_music_note_2_24_regular, this::onFediScrobbleClick),
				new ListItem<>(R.string.settings_cat_links, 0, R.drawable.ic_open_in_browser_24px, this::onLinksClick),
				new ListItem<>(R.string.settings_cat_data, 0, R.drawable.ic_fluent_archive_24_regular, this::onDataClick)
		));
		if(AccountSessionManager.get(accountID).isEligibleForDonations()){
			items.add(new ListItem<>(R.string.settings_manage_donations, 0, R.drawable.ic_settings_heart_24px, this::onManageDonationClick));
		}
		items.add(new ListItem<>(getString(R.string.about_app, getString(R.string.app_name)), null, R.drawable.ic_info_24px, this::onAboutClick, null));
		if(BuildConfig.DEBUG || BuildConfig.BUILD_TYPE.equals("appcenterPrivateBeta")){
			items.add(new ListItem<>("Debug settings", null, R.drawable.ic_bug_report_24px, i->Nav.go(getActivity(), SettingsDebugFragment.class, makeFragmentArgs()), null));
		}

		//noinspection unchecked
		onDataLoaded((List<ListItem<Object>>)(Object)items);

		AccountSession session=AccountSessionManager.get(accountID);
		session.reloadPreferences(null);
		session.updateAccountInfo();
		E.register(this);
	}

	@Override
	public void onDestroy(){
		super.onDestroy();
		E.unregister(this);
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	protected RecyclerView.Adapter<?> getAdapter(){
		View banner=getActivity().getLayoutInflater().inflate(R.layout.item_settings_banner, list, false);
		updateText=banner.findViewById(R.id.text);
		TextView bannerTitle=banner.findViewById(R.id.title);
		ImageView bannerIcon=banner.findViewById(R.id.icon);
		updateButton1=banner.findViewById(R.id.button);
		updateButton2=banner.findViewById(R.id.button2);
		bannerAdapter=new HideableSingleViewRecyclerAdapter(banner);
		bannerAdapter.setVisible(false);
		updateButton1.setOnClickListener(this::onUpdateButtonClick);
		updateButton2.setOnClickListener(this::onUpdateButtonClick);

		bannerTitle.setText(R.string.app_update_ready);
		bannerIcon.setImageResource(R.drawable.ic_apk_install_24px);

		MergeRecyclerAdapter adapter=new MergeRecyclerAdapter();
		adapter.addAdapter(bannerAdapter);
		adapter.addAdapter(super.getAdapter());
		return adapter;
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		if(GithubSelfUpdater.needSelfUpdating()){
			updateUpdateBanner();
		}
	}

	private Bundle makeFragmentArgs(){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		return args;
	}

	private void onAccountClick(SettingsAccountListItem<AccountSession> item){
		Bundle args=new Bundle();
		args.putString("account", item.parentObject.getID());
		Nav.go(getActivity(), SettingsAccountFragment.class, args);
	}

	private void onAddAccountClick(ListItem<?> item_){
		Nav.go(getActivity(), SplashFragment.class, null);
	}

	private void onAppearanceClick(ListItem<?> item_){
		Nav.go(getActivity(), SettingsDisplayFragment.class, makeFragmentArgs());
	}

	private void onTimelineClick(ListItem<?> item_){
		Nav.go(getActivity(), SettingsTimelineFragment.class, makeFragmentArgs());
	}

	private void onAccessibilityClick(ListItem<?> item_){
		Nav.go(getActivity(), SettingsAccessibilityFragment.class, makeFragmentArgs());
	}

	private void onMediaClick(ListItem<?> item_){
		Nav.go(getActivity(), SettingsMediaFragment.class, makeFragmentArgs());
	}

	private void onPostingClick(ListItem<?> item_){
		Nav.go(getActivity(), SettingsBehaviorFragment.class, makeFragmentArgs());
	}

	private void onTranslationClick(ListItem<?> item_){
		Nav.go(getActivity(), SettingsTranslationFragment.class, makeFragmentArgs());
	}

	private void onFediScrobbleClick(ListItem<?> item_){
		Nav.go(getActivity(), SettingsFediScrobbleFragment.class, makeFragmentArgs());
	}

	private void onLinksClick(ListItem<?> item_){
		Nav.go(getActivity(), SettingsLinksFragment.class, makeFragmentArgs());
	}

	private void onDataClick(ListItem<?> item_){
		Nav.go(getActivity(), SettingsDataFragment.class, makeFragmentArgs());
	}

	private void onAboutClick(ListItem<?> item_){
		Nav.go(getActivity(), SettingsAboutAppFragment.class, makeFragmentArgs());
	}

	private boolean useStagingEnvironmentForDonations(){
		return (BuildConfig.DEBUG || BuildConfig.BUILD_TYPE.equals("appcenterPrivateBeta")) && getActivity().getSharedPreferences("debug", Context.MODE_PRIVATE).getBoolean("donationsStaging", false);
	}

	private void onManageDonationClick(ListItem<?> item){
		UiUtils.launchWebBrowser(getActivity(), useStagingEnvironmentForDonations() ? "https://sponsor.staging.joinmastodon.org/donate/manage" : "https://sponsor.joinmastodon.org/donate/manage");
	}

	@Subscribe
	public void onSelfUpdateStateChanged(SelfUpdateStateChangedEvent ev){
		updateUpdateBanner();
	}

	@Subscribe
	public void onAccountLoggedOut(AccountLoggedOutEvent ev){
		for(int i=0;i<items.size();i++){
			if(items.get(i) instanceof SettingsAccountListItem<?> item && item.parentObject instanceof AccountSession as && as.getID().equals(ev.id)){
				items.remove(i);
				itemsAdapter.notifyItemRemoved(i);
				break;
			}
		}
	}

	private void updateUpdateBanner(){
		if(getActivity()==null || bannerAdapter==null)
			return;
		GithubSelfUpdater updater=GithubSelfUpdater.getInstance();
		if(updater==null){
			bannerAdapter.setVisible(false);
			return;
		}
		GithubSelfUpdater.UpdateState state=updater.getState();
		GithubSelfUpdater.UpdateInfo info=updater.getUpdateInfo();
		if(info==null || !org.joinmastodon.android.updater.UpdatePromptPolicy.hasActionableUpdate(state)){
			bannerAdapter.setVisible(false);
		}else{
			bannerAdapter.setVisible(true);
			String err=updater.getLastError();
			if(err!=null && !err.isEmpty() && state!=GithubSelfUpdater.UpdateState.DOWNLOADING){
				updateText.setText(getString(R.string.app_update_version, info.version)+"\n"+err);
			}else{
				updateText.setText(getString(R.string.app_update_version, info.version));
			}
			if(state==GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE){
				updateButton2.setVisibility(View.VISIBLE);
				updateButton2.setText(R.string.update_view_details);
				updateButton1.setEnabled(true);
				updateButton1.setText(getString(R.string.download_update, UiUtils.formatFileSize(getActivity(), info.size, true)));
			}else if(state==GithubSelfUpdater.UpdateState.DOWNLOADING){
				updateButton2.setVisibility(View.VISIBLE);
				updateButton2.setText(R.string.cancel);
				updateButton1.setEnabled(false);
				if(list!=null)
					list.removeCallbacks(updateDownloadProgressUpdater);
				updateDownloadProgressUpdater.run();
			}else if(state==GithubSelfUpdater.UpdateState.DOWNLOADED){
				updateButton2.setVisibility(View.VISIBLE);
				updateButton2.setText(R.string.update_view_details);
				updateButton1.setEnabled(true);
				updateButton1.setText(R.string.install_update);
			}
		}
	}

	private void onUpdateButtonClick(View v){
		GithubSelfUpdater updater=GithubSelfUpdater.getInstance();
		if(updater==null || getActivity()==null)
			return;
		GithubSelfUpdater.UpdateState state=updater.getState();
		if(v.getId()==R.id.button){
			if(state==GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE){
				org.joinmastodon.android.ui.UpdateDialogController.show(getActivity());
			}else if(state==GithubSelfUpdater.UpdateState.DOWNLOADED){
				updater.installUpdate(getActivity());
			}
		}else if(v.getId()==R.id.button2){
			if(state==GithubSelfUpdater.UpdateState.DOWNLOADING){
				updater.cancelDownload();
			}else{
				org.joinmastodon.android.ui.UpdateDialogController.show(getActivity());
			}
		}
	}
}
