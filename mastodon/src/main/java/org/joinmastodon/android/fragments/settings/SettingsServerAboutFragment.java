package org.joinmastodon.android.fragments.settings;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonAPIController;
import org.joinmastodon.android.api.requests.instance.GetInstanceExtendedDescription;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.model.viewmodel.AccountViewModel;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.utils.SystemUiCompat;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.ui.viewholders.AccountViewHolder;
import org.joinmastodon.android.ui.viewholders.SimpleListItemViewHolder;
import org.joinmastodon.android.ui.views.FixedAspectRatioImageView;
import org.joinmastodon.android.utils.ViewImageLoaderHolderTarget;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.IllformedLocaleException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.grishka.appkit.api.SimpleCallback;
import me.grishka.appkit.fragments.LoaderFragment;
import me.grishka.appkit.imageloader.ViewImageLoader;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.V;

public class SettingsServerAboutFragment extends LoaderFragment{
	private String accountID;
	private Instance instance;

	private WebView webView;
	private LinearLayout scrollingLayout;
	public ScrollView scroller;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		accountID=getArguments().getString("account");
		instance=AccountSessionManager.getInstance().getInstanceInfo(AccountSessionManager.get(accountID).domain);
		loadData();
	}

	@Override
	public View onCreateContentView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState){
		webView=new WebView(getActivity());
		// MAMMUT: audit S1.5 / Wave 2 S-L1 — instance extended descriptions are third-party
		// HTML rendered in-process; disable JS and file/content URI access, and restrict
		// navigation to the scheme allowlist via ServerAboutPolicy.
		webView.getSettings().setJavaScriptEnabled(false);
		webView.getSettings().setAllowFileAccess(false);
		webView.getSettings().setAllowContentAccess(false);
		webView.getSettings().setUseWideViewPort(true);
		webView.setWebViewClient(new WebViewClient(){
			@Override
			public void onPageFinished(WebView view, String url){
				dataLoaded();
			}

			@Override
			public boolean shouldOverrideUrlLoading(WebView view, String url){
				Uri uri=Uri.parse(url);
				switch(ServerAboutPolicy.actionFor(uri.getScheme())){
					case OPEN_BROWSER -> UiUtils.launchWebBrowser(getActivity(), url);
					case DISPATCH -> {
						Intent intent=new Intent(Intent.ACTION_VIEW, uri);
						intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
						try{
							startActivity(intent);
						}catch(ActivityNotFoundException x){
							Toast.makeText(getActivity(), R.string.no_app_to_handle_action, Toast.LENGTH_SHORT).show();
						}
					}
					case IGNORE -> {
						// non-allowlisted scheme (javascript:, tel:, file:, intent:, ...) — never dispatched
					}
				}
				return true;
			}
		});

		scrollingLayout=new LinearLayout(getActivity());
		scrollingLayout.setOrientation(LinearLayout.VERTICAL);
		scroller=new ScrollView(getActivity());
		scroller.setNestedScrollingEnabled(true);
		scroller.setClipToPadding(false);
		scroller.addView(scrollingLayout);

		if(!TextUtils.isEmpty(instance.getThumbnailURL())){
			FixedAspectRatioImageView banner=new FixedAspectRatioImageView(getActivity());
			banner.setAspectRatio(1.914893617f);
			banner.setScaleType(ImageView.ScaleType.CENTER_CROP);
			banner.setOutlineProvider(OutlineProviders.bottomRoundedRect(16));
			banner.setClipToOutline(true);
			ViewImageLoader.loadWithoutAnimation(banner, getResources().getDrawable(R.drawable.image_placeholder, getActivity().getTheme()), new UrlImageLoaderRequest(instance.getThumbnailURL()));
			LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			blp.bottomMargin=V.dp(24);
			scrollingLayout.addView(banner, blp);
		}else{
			scrollingLayout.setPadding(0, V.dp(24), 0, 0);
		}

		boolean needDivider=false;
		if(instance.getContactAccount()!=null){
			needDivider=true;
			TextView heading=new TextView(getActivity());
			heading.setTextAppearance(R.style.m3_title_small);
			heading.setTextColor(UiUtils.getThemeColor(getActivity(), R.attr.colorM3OnSurfaceVariant));
			heading.setSingleLine();
			heading.setText(R.string.server_administrator);
			heading.setGravity(Gravity.CENTER_VERTICAL);
			heading.setMinimumHeight(V.dp(20));
			LinearLayout.LayoutParams hlp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			hlp.bottomMargin=V.dp(4);
			hlp.leftMargin=hlp.rightMargin=V.dp(16);
			scrollingLayout.addView(heading, hlp);

			AccountViewModel model=new AccountViewModel(instance.getContactAccount(), accountID, getActivity());
			AccountViewHolder holder=new AccountViewHolder(this, scrollingLayout, null);
			holder.setStyle(AccountViewHolder.AccessoryType.NONE, false);
			holder.bind(model);
			holder.itemView.setBackground(UiUtils.getThemeDrawable(getActivity(), android.R.attr.selectableItemBackground));
			holder.itemView.setOnClickListener(v->holder.onClick());
			scrollingLayout.addView(holder.itemView);
			ViewImageLoader.load(new ViewImageLoaderHolderTarget(holder, 0), null, model.avaRequest, false);
			for(int i=0;i<model.emojiHelper.getImageCount();i++){
				ViewImageLoader.load(new ViewImageLoaderHolderTarget(holder, i+1), null, model.emojiHelper.getImageRequest(i), false);
			}
		}
		if(!TextUtils.isEmpty(instance.getContactEmail())){
			needDivider=true;
			SimpleListItemViewHolder holder=new SimpleListItemViewHolder(getActivity(), scrollingLayout);
			ListItem<Void> item=new ListItem<>(R.string.send_email_to_server_admin, 0, R.drawable.ic_mail_24px, i->{});
			holder.bind(item);
			holder.itemView.setBackground(UiUtils.getThemeDrawable(getActivity(), android.R.attr.selectableItemBackground));
			holder.itemView.setOnClickListener(v->openAdminEmail());
			scrollingLayout.addView(holder.itemView);
		}
		if(needDivider){
			View divider=new View(getActivity());
			divider.setBackgroundColor(UiUtils.getThemeColor(getActivity(), R.attr.colorM3OutlineVariant));
			LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, V.dp(1));
			dlp.leftMargin=dlp.rightMargin=V.dp(16);
			scrollingLayout.addView(divider, dlp);
		}
		scrollingLayout.addView(webView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

		return scroller;
	}

	@Override
	protected void doLoadData(){
		new GetInstanceExtendedDescription()
				.setCallback(new SimpleCallback<>(this){
					@Override
					public void onSuccess(GetInstanceExtendedDescription.Response result){
						Activity uiActivity=getActivity();
						if(uiActivity==null)
							return;
						HashMap<String, String> templateParams=new HashMap<>();
						templateParams.put("colorSurface", getThemeColorAsCss(R.attr.colorM3Surface, 1));
						templateParams.put("colorOnSurface", getThemeColorAsCss(R.attr.colorM3OnSurface, 1));
						templateParams.put("colorPrimary", getThemeColorAsCss(R.attr.colorM3Primary, 1));
						templateParams.put("colorPrimaryTransparent", getThemeColorAsCss(R.attr.colorM3Primary, 0.2f));
						templateParams.put("lang", ServerAboutPolicy.resolveLanguage(instance!=null ? instance.languages : null));
						templateParams.put("title", ServerAboutPolicy.buildDocumentTitle(
								getString(R.string.about_server),
								instance!=null ? instance.getDomain() : null,
								instance!=null ? instance.title : null));
						android.content.res.AssetManager assets=uiActivity.getAssets();
						MastodonAPIController.runInBackground(()->{
							String template;
							try(BufferedReader reader=new BufferedReader(new InputStreamReader(assets.open("server_about_template.htm")))){
								StringBuilder sb=new StringBuilder();
								String line;
								while((line=reader.readLine())!=null){
									sb.append(line);
									sb.append('\n');
								}
								template=sb.toString();
							}catch(IOException x){
								return;
							}

							// MAMMUT: audit S1.5 — the description is instance-controlled HTML; strip
							// active content before it reaches the WebView
							templateParams.put("content", ServerAboutPolicy.sanitizeHtml(result.content));
							final String html=ServerAboutPolicy.renderTemplate(template, templateParams);
							uiActivity.runOnUiThread(()->{
								if(getActivity()==null || webView==null)
									return;
								webView.loadDataWithBaseURL(null, html, "text/html; charset=utf-8", null, null);
							});
						});
					}
				})
				.exec(accountID);
	}

	@Override
	public void onRefresh(){}

	private void openAdminEmail(){
		Intent intent=new Intent(Intent.ACTION_VIEW, Uri.fromParts("mailto", instance.getContactEmail(), null));
		intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		try{
			startActivity(intent);
		}catch(ActivityNotFoundException x){
			Toast.makeText(getActivity(), R.string.no_app_to_handle_action, Toast.LENGTH_SHORT).show();
		}
	}

	@Override
	public void onApplyWindowInsets(WindowInsets insets){
		if(SystemUiCompat.isGestureNavigation(insets)){
			int bottomInset=SystemUiCompat.getSystemBarInsetBottom(insets);
			scroller.setPadding(0, 0, 0, bottomInset);
			progress.setPadding(0, 0, 0, bottomInset);
			insets=insets.inset(0, 0, 0, bottomInset);
		}else{
			scroller.setPadding(0, 0, 0, 0);
		}
		super.onApplyWindowInsets(insets);
	}

	private String getThemeColorAsCss(int attr, float alpha){
		int color=UiUtils.getThemeColor(getActivity(), attr);
		if(alpha==1f){
			return String.format(Locale.US, "#%06X", color & 0xFFFFFF);
		}else{
			int r=(color >> 16) & 0xFF;
			int g=(color >> 8) & 0xFF;
			int b=color & 0xFF;
			return "rgba("+r+","+g+","+b+","+alpha+")";
		}
	}

	// MAMMUT: audit S1.5 — pure navigation/sanitization policy for the server-about WebView,
	// extracted for JVM tests.
	public static class ServerAboutPolicy{
		public enum NavAction{
			OPEN_BROWSER, DISPATCH, IGNORE
		}

		// https/http go to the external browser, mailto may be handed to a viewer, anything
		// else (javascript:, tel:, file:, intent:, ...) is never dispatched
		public static NavAction actionFor(String scheme){
			if(scheme==null)
				return NavAction.IGNORE;
			return switch(scheme.toLowerCase(Locale.US)){
				case "https", "http" -> NavAction.OPEN_BROWSER;
				case "mailto" -> NavAction.DISPATCH;
				default -> NavAction.IGNORE;
			};
		}

		// Instance extended descriptions are admin-controlled HTML from a third-party server.
		// Clean with Jsoup using an explicit allowlist (no scripts, styles, iframes, forms,
		// event handlers, or inline style attributes that could overlay spoofed UI).
		private static final org.jsoup.safety.Safelist ABOUT_SAFELIST=new org.jsoup.safety.Safelist()
				.addTags("h1", "h2", "h3", "h4", "h5", "h6", "p", "br", "hr",
						"b", "strong", "i", "em", "u", "s", "del", "small", "sub", "sup",
						"code", "pre", "blockquote", "ul", "ol", "li", "dl", "dt", "dd",
						"a", "img", "span", "div")
				.addAttributes("a", "href")
				.addAttributes("img", "src", "alt")
				.addProtocols("a", "href", "https", "http", "mailto")
				.addProtocols("img", "src", "https");

		private static final Pattern BCP47_TAG_PATTERN=Pattern.compile("^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{1,8})*$");
		private static final Pattern TEMPLATE_PLACEHOLDER_PATTERN=Pattern.compile("\\{\\{(\\w+)\\}\\}");

		public static String sanitizeHtml(String html){
			if(html==null)
				return "";
			org.jsoup.nodes.Document.OutputSettings settings=new org.jsoup.nodes.Document.OutputSettings()
					.prettyPrint(false);
			return org.jsoup.Jsoup.clean(html, "", ABOUT_SAFELIST, settings);
		}

		public static String resolveLanguage(List<String> languages){
			return resolveLanguage(languages, Locale.getDefault());
		}

		public static String resolveLanguage(List<String> languages, Locale fallback){
			if(languages!=null){
				for(String candidate:languages){
					String valid=normalizeLanguageTag(candidate);
					if(valid!=null)
						return valid;
				}
			}
			if(fallback!=null){
				String fallbackTag=normalizeLanguageTag(fallback.toLanguageTag());
				if(fallbackTag!=null)
					return fallbackTag;
			}
			return "en";
		}

		private static String normalizeLanguageTag(String candidate){
			if(candidate==null)
				return null;
			String trimmed=candidate.trim();
			if(trimmed.isEmpty() || !BCP47_TAG_PATTERN.matcher(trimmed).matches())
				return null;
			try{
				Locale locale=new Locale.Builder().setLanguageTag(trimmed).build();
				if(locale.getLanguage().isEmpty())
					return null;
				String tag=locale.toLanguageTag();
				if(tag==null || tag.isEmpty() || "und".equalsIgnoreCase(tag) || !BCP47_TAG_PATTERN.matcher(tag).matches())
					return null;
				return tag;
			}catch(IllformedLocaleException x){
				return null;
			}
		}

		public static String escapeHtml(String text){
			if(text==null || text.isEmpty())
				return "";
			StringBuilder out=new StringBuilder(text.length());
			for(int i=0;i<text.length();i++){
				char c=text.charAt(i);
				switch(c){
					case '&' -> out.append("&amp;");
					case '<' -> out.append("&lt;");
					case '>' -> out.append("&gt;");
					case '"' -> out.append("&quot;");
					case '\'' -> out.append("&#39;");
					default -> out.append(c);
				}
			}
			return out.toString();
		}

		public static String buildDocumentTitle(String aboutLabel, String serverDomain, String serverTitle){
			String label=aboutLabel!=null ? aboutLabel.trim() : "";
			String server=serverDomain!=null ? serverDomain.trim() : "";
			if(server.isEmpty() && serverTitle!=null)
				server=serverTitle.trim();
			String combined;
			if(!label.isEmpty() && !server.isEmpty()){
				combined=label+" — "+server;
			}else if(!label.isEmpty()){
				combined=label;
			}else{
				combined=server;
			}
			return escapeHtml(combined);
		}

		public static String renderTemplate(String template, Map<String, String> params){
			if(template==null)
				return "";
			if(params==null || params.isEmpty())
				return template;
			Matcher matcher=TEMPLATE_PLACEHOLDER_PATTERN.matcher(template);
			StringBuilder sb=new StringBuilder(template.length());
			while(matcher.find()){
				String key=matcher.group(1);
				String replacement=params.get(key);
				if(replacement!=null){
					matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
				}else{
					matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
				}
			}
			matcher.appendTail(sb);
			return sb.toString();
		}
	}
}
