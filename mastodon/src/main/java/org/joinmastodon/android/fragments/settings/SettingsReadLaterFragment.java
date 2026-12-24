package org.joinmastodon.android.fragments.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.GlobalUserPreferences.ReadLaterService;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.AltTextGeneratorClient;
import org.joinmastodon.android.api.MastodonErrorResponse;
import org.joinmastodon.android.api.ReadLaterClient;
import org.joinmastodon.android.api.ReadLaterTlsHelper;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.ReadLaterActions;
import org.joinmastodon.android.ui.Snackbar;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import androidx.annotation.Nullable;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.utils.V;

/**
 * MAMMUT: Opt-in "Send Link to Read-Later" configuration supporting Linkding, Karakeep,
 * Linkwarden, Wallabag, Raindrop.io, Readwise Reader, and Custom Webhooks.
 */
public class SettingsReadLaterFragment extends BaseSettingsFragment<Void>{
	private static final ReadLaterService[] SERVICE_OPTIONS={
			ReadLaterService.OFF,
			ReadLaterService.LINKDING,
			ReadLaterService.KARAKEEP,
			ReadLaterService.LINKWARDEN,
			ReadLaterService.WALLABAG,
			ReadLaterService.RAINDROP,
			ReadLaterService.READWISE,
			ReadLaterService.WEBHOOK
	};

	private ListItem<Void> serviceItem;
	private ListItem<Void> serverUrlItem;
	private ListItem<Void> apiTokenItem;
	private ListItem<Void> wallabagClientIdItem;
	private ListItem<Void> wallabagClientSecretItem;
	private ListItem<Void> wallabagUsernameItem;
	private ListItem<Void> wallabagPasswordItem;
	private ListItem<Void> testConnectionItem;
	private CheckableListItem<Void> trustUserCertsItem;
	private ListItem<Void> pinnedCertItem;
	private ListItem<Void> defaultTagsItem;
	private CheckableListItem<Void> showCardButtonItem;
	private CheckableListItem<Void> alsoBookmarkItem;

	private ReadLaterClient.Handle testHandle;
	private boolean testingConnection;
	private boolean inspectingCert;
	private int inspectGeneration;
	private String lastTestStatus;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings_read_later_title);
		onDataLoaded(buildItems());
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	protected void onHidden(){
		super.onHidden();
		persistToggles();
		E.post(new StatusDisplaySettingsChangedEvent(accountID));
	}

	@Override
	public void onDestroy(){
		super.onDestroy();
		cancelTest();
		cancelInspect();
	}

	private List<ListItem<Void>> buildItems(){
		ArrayList<ListItem<Void>> items=new ArrayList<>();
		ReadLaterService svc=GlobalUserPreferences.readLaterService==null
				? ReadLaterService.OFF
				: GlobalUserPreferences.readLaterService;

		serviceItem=new ListItem<>(
				getString(R.string.settings_read_later_service),
				ReadLaterActions.serviceDisplayName(getActivity(), svc),
				R.drawable.ic_fluent_reading_list_add_24_regular,
				this::onServiceClick);
		items.add(serviceItem);

		if(svc==ReadLaterService.OFF){
			return items;
		}

		items.add(new SectionHeaderListItem(R.string.settings_read_later_section_connection));

		if(usesServerUrl(svc)){
			int titleRes=svc==ReadLaterService.WEBHOOK
					? R.string.settings_read_later_webhook_url
					: R.string.settings_read_later_server_url;
			serverUrlItem=new ListItem<>(
					getString(titleRes),
					getServerUrlSubtitle(),
					R.drawable.ic_fluent_link_24_regular,
					this::onServerUrlClick);
			items.add(serverUrlItem);
		}else{
			serverUrlItem=null;
		}

		if(svc==ReadLaterService.WALLABAG){
			apiTokenItem=null;
			wallabagClientIdItem=new ListItem<>(
					getString(R.string.settings_read_later_wallabag_client_id),
					getPlainSubtitle(GlobalUserPreferences.readLaterWallabagClientId),
					R.drawable.ic_fluent_key_24_regular,
					i->openInputDialog(
							R.string.settings_read_later_wallabag_client_id,
							0,
							null,
							InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
							()->GlobalUserPreferences.readLaterWallabagClientId,
							null,
							val->{
								GlobalUserPreferences.readLaterWallabagClientId=val;
								saveAndClearRuntimeCaches();
								wallabagClientIdItem.subtitle=getPlainSubtitle(val);
								rebindItem(wallabagClientIdItem);
								resetTestStatus();
							}));
			wallabagClientSecretItem=new ListItem<>(
					getString(R.string.settings_read_later_wallabag_client_secret),
					getMaskedSubtitle(GlobalUserPreferences.readLaterWallabagClientSecret),
					R.drawable.ic_fluent_lock_closed_24_regular,
					i->openInputDialog(
							R.string.settings_read_later_wallabag_client_secret,
							0,
							null,
							InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
							()->GlobalUserPreferences.readLaterWallabagClientSecret,
							null,
							val->{
								GlobalUserPreferences.readLaterWallabagClientSecret=val;
								saveAndClearRuntimeCaches();
								wallabagClientSecretItem.subtitle=getMaskedSubtitle(val);
								rebindItem(wallabagClientSecretItem);
								resetTestStatus();
							}));
			wallabagUsernameItem=new ListItem<>(
					getString(R.string.settings_read_later_wallabag_username),
					getPlainSubtitle(GlobalUserPreferences.readLaterWallabagUsername),
					R.drawable.ic_fluent_person_24_regular,
					i->openInputDialog(
							R.string.settings_read_later_wallabag_username,
							0,
							null,
							InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
							()->GlobalUserPreferences.readLaterWallabagUsername,
							null,
							val->{
								GlobalUserPreferences.readLaterWallabagUsername=val;
								saveAndClearRuntimeCaches();
								wallabagUsernameItem.subtitle=getPlainSubtitle(val);
								rebindItem(wallabagUsernameItem);
								resetTestStatus();
							}));
			wallabagPasswordItem=new ListItem<>(
					getString(R.string.settings_read_later_wallabag_password),
					getMaskedSubtitle(GlobalUserPreferences.readLaterWallabagPassword),
					R.drawable.ic_fluent_lock_closed_24_regular,
					i->openInputDialog(
							R.string.settings_read_later_wallabag_password,
							0,
							null,
							InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
							()->GlobalUserPreferences.readLaterWallabagPassword,
							null,
							val->{
								GlobalUserPreferences.readLaterWallabagPassword=val;
								saveAndClearRuntimeCaches();
								wallabagPasswordItem.subtitle=getMaskedSubtitle(val);
								rebindItem(wallabagPasswordItem);
								resetTestStatus();
							}));
			items.add(wallabagClientIdItem);
			items.add(wallabagClientSecretItem);
			items.add(wallabagUsernameItem);
			items.add(wallabagPasswordItem);
		}else{
			wallabagClientIdItem=null;
			wallabagClientSecretItem=null;
			wallabagUsernameItem=null;
			wallabagPasswordItem=null;
			int tokenTitleRes=svc==ReadLaterService.WEBHOOK
					? R.string.settings_read_later_bearer_token_optional
					: R.string.settings_read_later_api_token;
			apiTokenItem=new ListItem<>(
					getString(tokenTitleRes),
					getMaskedSubtitle(GlobalUserPreferences.readLaterApiToken),
					R.drawable.ic_fluent_key_24_regular,
					this::onApiTokenClick);
			items.add(apiTokenItem);
		}

		testConnectionItem=new ListItem<>(
				getString(R.string.settings_read_later_test),
				getTestSubtitle(svc),
				R.drawable.ic_fluent_cloud_checkmark_24_regular,
				this::onTestConnectionClick);
		items.add(testConnectionItem);

		if(usesServerUrl(svc)){
			items.add(new SectionHeaderListItem(R.string.settings_read_later_section_security));
			trustUserCertsItem=new CheckableListItem<>(
					R.string.settings_read_later_trust_user_certs,
					R.string.settings_read_later_trust_user_certs_summary,
					CheckableListItem.Style.SWITCH,
					GlobalUserPreferences.readLaterTrustUserCerts,
					R.drawable.ic_fluent_shield_24_regular,
					this::onTrustUserCertsClick);
			trustUserCertsItem.checkedChangeListener=checked->{
				trustUserCertsItem.checked=checked;
				onTrustUserCertsChanged();
			};
			pinnedCertItem=new ListItem<>(
					getString(R.string.settings_read_later_pinned_cert),
					getPinnedCertSubtitle(),
					R.drawable.ic_fluent_certificate_24_regular,
					this::onPinnedCertClick);
			items.add(trustUserCertsItem);
			items.add(pinnedCertItem);
		}else{
			trustUserCertsItem=null;
			pinnedCertItem=null;
		}

		items.add(new SectionHeaderListItem(R.string.settings_read_later_section_triggers));

		defaultTagsItem=new ListItem<>(
				getString(R.string.settings_read_later_default_tags),
				getDefaultTagsSubtitle(),
				R.drawable.ic_fluent_tag_24_regular,
				this::onDefaultTagsClick);
		showCardButtonItem=new CheckableListItem<>(
				R.string.settings_read_later_show_card_button,
				R.string.settings_read_later_show_card_button_summary,
				CheckableListItem.Style.SWITCH,
				GlobalUserPreferences.readLaterShowCardButton,
				R.drawable.ic_fluent_reading_list_24_regular,
				this::onToggleClick);
		showCardButtonItem.checkedChangeListener=checked->{
			showCardButtonItem.checked=checked;
			persistToggles();
		};
		alsoBookmarkItem=new CheckableListItem<>(
				R.string.settings_read_later_also_bookmark,
				R.string.settings_read_later_also_bookmark_summary,
				CheckableListItem.Style.SWITCH,
				GlobalUserPreferences.readLaterAlsoBookmark,
				R.drawable.ic_fluent_bookmark_24_regular,
				this::onToggleClick);
		alsoBookmarkItem.checkedChangeListener=checked->{
			alsoBookmarkItem.checked=checked;
			persistToggles();
		};

		items.add(defaultTagsItem);
		items.add(showCardButtonItem);
		items.add(alsoBookmarkItem);
		return items;
	}

	private void rebuildItems(){
		cancelTest();
		cancelInspect();
		lastTestStatus=null;
		data.clear();
		data.addAll(buildItems());
		if(itemsAdapter!=null)
			itemsAdapter.notifyDataSetChanged();
	}

	private static boolean usesServerUrl(ReadLaterService svc){
		return svc==ReadLaterService.LINKDING
				|| svc==ReadLaterService.KARAKEEP
				|| svc==ReadLaterService.LINKWARDEN
				|| svc==ReadLaterService.WALLABAG
				|| svc==ReadLaterService.WEBHOOK;
	}

	private String getServerUrlSubtitle(){
		return TextUtils.isEmpty(GlobalUserPreferences.readLaterServerUrl)
				? getString(R.string.settings_read_later_not_configured)
				: GlobalUserPreferences.readLaterServerUrl;
	}

	private String getPlainSubtitle(@Nullable String value){
		return TextUtils.isEmpty(value)
				? getString(R.string.settings_read_later_not_configured)
				: value;
	}

	private String getMaskedSubtitle(@Nullable String value){
		String masked=AltTextGeneratorClient.maskApiKey(value);
		return masked.isEmpty() ? getString(R.string.settings_read_later_api_token_not_set) : masked;
	}

	private String getDefaultTagsSubtitle(){
		List<String> tags=ReadLaterClient.parseTags(GlobalUserPreferences.readLaterDefaultTags);
		return tags.isEmpty()
				? getString(R.string.settings_read_later_default_tags_none)
				: String.join(", ", tags);
	}

	private String getTestSubtitle(ReadLaterService svc){
		if(testingConnection)
			return getString(R.string.settings_read_later_testing);
		if(!TextUtils.isEmpty(lastTestStatus))
			return lastTestStatus;
		return getString(svc==ReadLaterService.WEBHOOK
				? R.string.settings_read_later_test_webhook_summary
				: R.string.settings_read_later_test_summary);
	}

	private String getPinnedCertSubtitle(){
		if(inspectingCert)
			return getString(R.string.settings_read_later_cert_inspecting);
		String pinnedHost=GlobalUserPreferences.readLaterTrustedCertHost;
		String pinnedFp=ReadLaterTlsHelper.normalizeFingerprint(GlobalUserPreferences.readLaterTrustedCertSha256);
		if(TextUtils.isEmpty(pinnedHost) || TextUtils.isEmpty(pinnedFp))
			return getString(R.string.settings_read_later_pinned_cert_none);
		String currentHostPort=ReadLaterTlsHelper.hostPortKey(GlobalUserPreferences.readLaterServerUrl);
		if(!TextUtils.isEmpty(currentHostPort) && pinnedHost.equalsIgnoreCase(currentHostPort)){
			return getString(R.string.settings_read_later_pinned_cert_active,
					pinnedHost, ReadLaterTlsHelper.shortFingerprint(pinnedFp));
		}
		return getString(R.string.settings_read_later_pinned_cert_mismatch, pinnedHost);
	}

	private void refreshPinnedCertItem(){
		if(pinnedCertItem!=null){
			pinnedCertItem.subtitle=getPinnedCertSubtitle();
			rebindItem(pinnedCertItem);
		}
	}

	private void onServiceClick(ListItem<?> item_){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		String[] labels=new String[SERVICE_OPTIONS.length];
		int selected=0;
		for(int i=0;i<SERVICE_OPTIONS.length;i++){
			labels[i]=ReadLaterActions.serviceDisplayName(ctx, SERVICE_OPTIONS[i]);
			if(SERVICE_OPTIONS[i]==GlobalUserPreferences.readLaterService)
				selected=i;
		}
		new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.settings_read_later_service)
				.setSingleChoiceItems(labels, selected, (dlg, which)->{
					dlg.dismiss();
					ReadLaterService chosen=SERVICE_OPTIONS[which];
					if(chosen!=GlobalUserPreferences.readLaterService){
						GlobalUserPreferences.readLaterService=chosen;
						saveAndClearRuntimeCaches();
						rebuildItems();
					}
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void onServerUrlClick(ListItem<?> item_){
		ReadLaterService svc=GlobalUserPreferences.readLaterService;
		boolean isWebhook=svc==ReadLaterService.WEBHOOK;
		int titleRes=isWebhook ? R.string.settings_read_later_webhook_url : R.string.settings_read_later_server_url;
		int hintRes=isWebhook ? R.string.settings_read_later_webhook_url_hint : R.string.settings_read_later_server_url_hint;
		String supporting=isWebhook
				? getString(R.string.settings_read_later_webhook_url_summary)
				: getString(R.string.settings_read_later_server_url_summary, ReadLaterActions.serviceDisplayName(getActivity(), svc));
		int invalidRes=isWebhook ? R.string.settings_read_later_webhook_url_invalid : R.string.settings_read_later_server_url_invalid;

		openInputDialog(
				titleRes,
				hintRes,
				supporting,
				InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
				()->GlobalUserPreferences.readLaterServerUrl,
				raw->{
					if(raw.isEmpty())
						return "";
					return isWebhook ? ReadLaterClient.normalizeWebhookUrl(raw) : ReadLaterClient.normalizeServerBaseUrl(raw);
				},
				normalized->{
					if(normalized==null){
						throw new IllegalArgumentException(getString(invalidRes));
					}
					GlobalUserPreferences.readLaterServerUrl=normalized;
					saveAndClearRuntimeCaches();
					if(serverUrlItem!=null){
						serverUrlItem.subtitle=getServerUrlSubtitle();
						rebindItem(serverUrlItem);
					}
					refreshPinnedCertItem();
					resetTestStatus();
				});
	}

	private void onApiTokenClick(ListItem<?> item_){
		ReadLaterService svc=GlobalUserPreferences.readLaterService;
		int titleRes=svc==ReadLaterService.WEBHOOK
				? R.string.settings_read_later_bearer_token_optional
				: R.string.settings_read_later_api_token;
		String helper=switch(svc){
			case LINKDING -> getString(R.string.settings_read_later_token_hint_linkding);
			case KARAKEEP -> getString(R.string.settings_read_later_token_hint_karakeep);
			case LINKWARDEN -> getString(R.string.settings_read_later_token_hint_linkwarden);
			case RAINDROP -> getString(R.string.settings_read_later_token_hint_raindrop);
			case READWISE -> getString(R.string.settings_read_later_token_hint_readwise);
			case WEBHOOK -> getString(R.string.settings_read_later_token_optional_summary);
			default -> null;
		};
		openInputDialog(
				titleRes,
				R.string.settings_read_later_token_hint,
				helper,
				InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
				()->GlobalUserPreferences.readLaterApiToken,
				null,
				val->{
					GlobalUserPreferences.readLaterApiToken=val;
					saveAndClearRuntimeCaches();
					if(apiTokenItem!=null){
						apiTokenItem.subtitle=getMaskedSubtitle(val);
						rebindItem(apiTokenItem);
					}
					resetTestStatus();
				});
	}

	private void onDefaultTagsClick(ListItem<?> item_){
		openInputDialog(
				R.string.settings_read_later_default_tags,
				R.string.settings_read_later_default_tags_hint,
				getString(R.string.settings_read_later_default_tags_summary),
				InputType.TYPE_CLASS_TEXT,
				()->GlobalUserPreferences.readLaterDefaultTags,
				null,
				val->{
					List<String> parsed=ReadLaterClient.parseTags(val);
					GlobalUserPreferences.readLaterDefaultTags=parsed.isEmpty() ? "" : String.join(", ", parsed);
					saveAndClearRuntimeCaches();
					if(defaultTagsItem!=null){
						defaultTagsItem.subtitle=getDefaultTagsSubtitle();
						rebindItem(defaultTagsItem);
					}
				});
	}

	private void openInputDialog(
			int titleRes,
			int hintRes,
			@Nullable String supportingText,
			int inputType,
			Supplier<String> currentGetter,
			@Nullable Function<String, String> validator,
			Consumer<String> onValidSave){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		LinearLayout wrap=new LinearLayout(ctx);
		wrap.setOrientation(LinearLayout.VERTICAL);
		int pad=V.dp(24);
		wrap.setPadding(pad, V.dp(12), pad, 0);

		EditText field=new EditText(ctx);
		if(hintRes!=0)
			field.setHint(hintRes);
		field.setInputType(inputType);
		field.setSingleLine(true);
		String current=currentGetter.get();
		if(current!=null){
			field.setText(current);
			field.setSelection(field.getText().length());
		}
		wrap.addView(field);

		M3AlertDialogBuilder builder=new M3AlertDialogBuilder(ctx)
				.setTitle(titleRes);
		if(!TextUtils.isEmpty(supportingText))
			builder.setSupportingText(supportingText);
		builder.setView(wrap)
				.setPositiveButton(R.string.save, null)
				.setNegativeButton(R.string.cancel, null);
		if(!TextUtils.isEmpty(current)){
			builder.setNeutralButton(R.string.settings_read_later_clear, (d, w)->onValidSave.accept(""));
		}

		AlertDialog dialog=builder.show();
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
			String raw=field.getText()==null ? "" : field.getText().toString();
			String trimmed=raw.trim();
			if(validator!=null){
				String validated=validator.apply(trimmed);
				if(validated==null){
					try{
						onValidSave.accept(null);
					}catch(IllegalArgumentException invalid){
						field.setError(invalid.getMessage());
					}
					return;
				}
				trimmed=validated;
			}
			onValidSave.accept(trimmed);
			dialog.dismiss();
		});
	}

	private void onTestConnectionClick(ListItem<?> item_){
		Context ctx=getActivity();
		if(ctx==null || testingConnection)
			return;
		ReadLaterClient.Config cfg=ReadLaterClient.Config.fromPreferences();
		if(!ReadLaterClient.isConfigured(cfg)){
			new M3AlertDialogBuilder(ctx)
					.setTitle(R.string.settings_read_later_test_failed_title)
					.setMessage(R.string.settings_read_later_test_incomplete)
					.setPositiveButton(R.string.ok, null)
					.show();
			return;
		}
		cancelTest();
		testingConnection=true;
		if(testConnectionItem!=null){
			testConnectionItem.subtitle=getTestSubtitle(cfg.service);
			rebindItem(testConnectionItem);
		}
		final String serviceName=ReadLaterActions.serviceDisplayName(ctx, cfg.service);
		testHandle=ReadLaterClient.testConnection(cfg, new Callback<>(){
			@Override
			public void onSuccess(Void result){
				testingConnection=false;
				testHandle=null;
				Context activity=getActivity();
				if(activity==null)
					return;
				lastTestStatus=activity.getString(R.string.settings_read_later_test_ok, serviceName);
				if(testConnectionItem!=null){
					testConnectionItem.subtitle=lastTestStatus;
					rebindItem(testConnectionItem);
				}
				Snackbar.showMessage(activity, lastTestStatus, Snackbar.DURATION_SHORT);
			}

			@Override
			public void onError(ErrorResponse error){
				testingConnection=false;
				testHandle=null;
				Context activity=getActivity();
				if(activity==null)
					return;
				String msg=(error instanceof MastodonErrorResponse mer && !TextUtils.isEmpty(mer.error))
						? mer.error
						: "Unknown error";
				lastTestStatus=activity.getString(R.string.settings_read_later_test_failed_summary, msg);
				if(testConnectionItem!=null){
					testConnectionItem.subtitle=lastTestStatus;
					rebindItem(testConnectionItem);
				}
				if(usesServerUrl(cfg.service)
						&& !TextUtils.isEmpty(cfg.serverUrl)
						&& ReadLaterClient.isCertificateError(error)){
					inspectAndPromptCertificate(cfg.serverUrl, true);
					return;
				}
				new M3AlertDialogBuilder(activity)
						.setTitle(R.string.settings_read_later_test_failed_title)
						.setMessage(msg)
						.setPositiveButton(R.string.ok, null)
						.show();
			}
		});
	}

	private void onTrustUserCertsClick(ListItem<?> item){
		toggleCheckableItem(item);
		onTrustUserCertsChanged();
	}

	private void onTrustUserCertsChanged(){
		if(trustUserCertsItem!=null)
			GlobalUserPreferences.readLaterTrustUserCerts=trustUserCertsItem.checked;
		saveAndClearRuntimeCaches();
		resetTestStatus();
	}

	private void onPinnedCertClick(ListItem<?> item_){
		Context ctx=getActivity();
		if(ctx==null || inspectingCert)
			return;
		String pinnedHost=GlobalUserPreferences.readLaterTrustedCertHost;
		String pinnedFp=ReadLaterTlsHelper.normalizeFingerprint(GlobalUserPreferences.readLaterTrustedCertSha256);
		if(!TextUtils.isEmpty(pinnedHost) && !TextUtils.isEmpty(pinnedFp)){
			String message=pinnedHost+"\n\nSHA-256:\n"+pinnedFp;
			M3AlertDialogBuilder builder=new M3AlertDialogBuilder(ctx);
			builder.setTitle(R.string.settings_read_later_cert_manage_title)
					.setMessage(message)
					.setPositiveButton(R.string.settings_read_later_cert_forget, (d, w)->{
						GlobalUserPreferences.readLaterTrustedCertHost="";
						GlobalUserPreferences.readLaterTrustedCertSha256="";
						saveAndClearRuntimeCaches();
						refreshPinnedCertItem();
						resetTestStatus();
						Context activity=getActivity();
						if(activity!=null){
							Snackbar.showMessage(activity,
									activity.getString(R.string.settings_read_later_cert_removed_toast),
									Snackbar.DURATION_SHORT);
						}
					})
					.setNegativeButton(R.string.cancel, null);
			String currentUrl=GlobalUserPreferences.readLaterServerUrl;
			if(!TextUtils.isEmpty(currentUrl) && !ReadLaterTlsHelper.hostPortKey(currentUrl).isEmpty()){
				builder.setNeutralButton(R.string.retry, (d, w)->inspectAndPromptCertificate(currentUrl, false));
			}
			builder.show();
			return;
		}
		String currentUrl=GlobalUserPreferences.readLaterServerUrl;
		if(TextUtils.isEmpty(currentUrl) || ReadLaterTlsHelper.hostPortKey(currentUrl).isEmpty()){
			int invalidRes=GlobalUserPreferences.readLaterService==ReadLaterService.WEBHOOK
					? R.string.settings_read_later_webhook_url_invalid
					: R.string.settings_read_later_server_url_invalid;
			Snackbar.showMessage(ctx, ctx.getString(invalidRes), Snackbar.DURATION_SHORT);
			return;
		}
		inspectAndPromptCertificate(currentUrl, false);
	}

	private void inspectAndPromptCertificate(String serverUrl, boolean retestAfterTrust){
		Context ctx=getActivity();
		if(ctx==null || inspectingCert)
			return;
		inspectingCert=true;
		final int gen=++inspectGeneration;
		refreshPinnedCertItem();
		Snackbar.showMessage(ctx, ctx.getString(R.string.settings_read_later_cert_inspecting), Snackbar.DURATION_SHORT);

		ReadLaterClient.inspectCertificate(serverUrl, GlobalUserPreferences.readLaterTrustUserCerts, new Callback<>(){
			@Override
			public void onSuccess(ReadLaterTlsHelper.ServerCertInfo info){
				if(gen!=inspectGeneration)
					return;
				inspectingCert=false;
				refreshPinnedCertItem();
				Context activity=getActivity();
				if(activity==null)
					return;
				if(info.trustedBySystem && info.hostnameMatches && !info.expiredOrNotYetValid){
					Snackbar.showMessage(activity,
							activity.getString(R.string.settings_read_later_cert_already_trusted),
							Snackbar.DURATION_SHORT);
					return;
				}
				StringBuilder body=new StringBuilder();
				body.append(activity.getString(R.string.settings_read_later_cert_dialog_intro));
				if(!info.hostnameMatches){
					body.append("\n\n").append(activity.getString(R.string.settings_read_later_cert_warning_hostname, info.host));
				}
				if(info.expiredOrNotYetValid){
					body.append("\n\n").append(activity.getString(R.string.settings_read_later_cert_warning_expired));
				}
				body.append("\n\n").append(activity.getString(
						R.string.settings_read_later_cert_details,
						info.hostPort,
						info.subject,
						info.issuer,
						info.validFrom,
						info.validUntil,
						info.sha256Fingerprint));

				new M3AlertDialogBuilder(activity)
						.setTitle(R.string.settings_read_later_cert_dialog_title)
						.setMessage(body.toString())
						.setPositiveButton(R.string.settings_read_later_cert_trust, (d, w)->{
							GlobalUserPreferences.readLaterTrustedCertHost=info.hostPort;
							GlobalUserPreferences.readLaterTrustedCertSha256=info.sha256Fingerprint;
							saveAndClearRuntimeCaches();
							refreshPinnedCertItem();
							resetTestStatus();
							Context act=getActivity();
							if(act!=null){
								Snackbar.showMessage(act,
										act.getString(R.string.settings_read_later_cert_trusted_toast, info.hostPort),
										Snackbar.DURATION_SHORT);
							}
							if(retestAfterTrust && testConnectionItem!=null){
								onTestConnectionClick(testConnectionItem);
							}
						})
						.setNegativeButton(R.string.cancel, null)
						.show();
			}

			@Override
			public void onError(ErrorResponse error){
				if(gen!=inspectGeneration)
					return;
				inspectingCert=false;
				refreshPinnedCertItem();
				Context activity=getActivity();
				if(activity==null)
					return;
				String reason=(error instanceof MastodonErrorResponse mer && !TextUtils.isEmpty(mer.error))
						? mer.error
						: "Unknown error";
				new M3AlertDialogBuilder(activity)
						.setTitle(R.string.settings_read_later_cert_dialog_title)
						.setMessage(activity.getString(R.string.settings_read_later_cert_inspect_failed, reason))
						.setPositiveButton(R.string.ok, null)
						.show();
			}
		});
	}

	private void onToggleClick(ListItem<?> item){
		toggleCheckableItem(item);
		persistToggles();
	}

	private void persistToggles(){
		if(trustUserCertsItem!=null)
			GlobalUserPreferences.readLaterTrustUserCerts=trustUserCertsItem.checked;
		if(showCardButtonItem!=null)
			GlobalUserPreferences.readLaterShowCardButton=showCardButtonItem.checked;
		if(alsoBookmarkItem!=null)
			GlobalUserPreferences.readLaterAlsoBookmark=alsoBookmarkItem.checked;
		GlobalUserPreferences.save();
	}

	private void saveAndClearRuntimeCaches(){
		GlobalUserPreferences.save();
		ReadLaterClient.clearTokenCache();
		ReadLaterClient.clearSessionState();
	}

	private void resetTestStatus(){
		lastTestStatus=null;
		if(!testingConnection && testConnectionItem!=null){
			testConnectionItem.subtitle=getTestSubtitle(GlobalUserPreferences.readLaterService);
			rebindItem(testConnectionItem);
		}
	}

	private void cancelTest(){
		testingConnection=false;
		if(testHandle!=null){
			testHandle.cancel();
			testHandle=null;
		}
	}

	private void cancelInspect(){
		inspectingCert=false;
		inspectGeneration++;
	}
}
