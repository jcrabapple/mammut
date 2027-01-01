package org.joinmastodon.android.fragments.onboarding;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonAPIController;
import org.joinmastodon.android.api.MastodonErrorResponse;
import org.joinmastodon.android.api.requests.instance.GetInstanceV1;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.model.InstanceV1;
import org.joinmastodon.android.model.InstanceV2;
import org.joinmastodon.android.model.catalog.CatalogInstance;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.M3LoadingDialog;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.IOException;
import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import javax.xml.parsers.DocumentBuilderFactory;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.fragments.BaseRecyclerFragment;
import me.grishka.appkit.utils.BindableViewHolder;
import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;

abstract class InstanceCatalogFragment extends BaseRecyclerFragment<CatalogInstance>{
	protected RecyclerView.Adapter adapter;
	protected CatalogInstance chosenInstance;
	protected Button nextButton;
	protected EditText searchEdit;
	protected Runnable searchDebouncer=this::onSearchChangedDebounced;
	protected String currentSearchQuery;
	protected String currentSearchQueryButWithCasePreserved;
	protected String loadingInstanceDomain;
	protected HashMap<String, Instance> instancesCache=new HashMap<>();
	protected View buttonBar;
	protected List<CatalogInstance> filteredData=new ArrayList<>();
	protected APIRequest<Instance> loadingInstanceRequest;
	protected Call loadingInstanceRedirectRequest;
	protected AlertDialog instanceProgressDialog;
	protected HashMap<String, String> redirects=new HashMap<>();
	protected HashMap<String, String> redirectsInverse=new HashMap<>();
	protected boolean isSignup;
	protected CatalogInstance fakeInstance=new CatalogInstance();

	public InstanceCatalogFragment(int layout, int perPage){
		super(layout, perPage);
	}

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		isSignup=getArguments() != null && getArguments().getBoolean("signup");
	}

	protected abstract void proceedWithAuthOrSignup(Instance instance);

	enum SubmissionAction{
		SHOW_INVALID_DOMAIN_ERROR,
		PROCEED_CACHED,
		SHOW_PROGRESS_AND_LOAD,
		SHOW_PROGRESS_AND_WAIT
	}

	enum LoadPreflightAction{
		INVALID_SILENT,
		INVALID_REPORT_ERROR,
		CACHE_HIT_SILENT,
		CACHE_HIT_PROCEED,
		ALREADY_LOADING,
		START_LOAD
	}

	protected boolean onSearchEnterPressed(TextView v, int actionId, KeyEvent event){
		if(event!=null && event.getAction()!=KeyEvent.ACTION_DOWN)
			return true;
		currentSearchQuery=searchEdit.getText().toString().toLowerCase(Locale.ROOT).trim();
		currentSearchQueryButWithCasePreserved=searchEdit.getText().toString().trim();
		updateFilteredList();
		searchEdit.removeCallbacks(searchDebouncer);
		String domain=validateAndNormalizeDomain(currentSearchQuery);
		SubmissionAction action=resolveSubmissionAction(domain, instancesCache, null);
		switch(action){
			case SHOW_INVALID_DOMAIN_ERROR -> showInvalidDomainError();
			case PROCEED_CACHED -> proceedWithAuthOrSignup(instancesCache.get(domain));
			case SHOW_PROGRESS_AND_LOAD, SHOW_PROGRESS_AND_WAIT -> {
				showProgressDialog();
				loadInstanceInfo(domain, false);
			}
		}
		return true;
	}

	protected void onSearchChangedDebounced(){
		currentSearchQuery=searchEdit.getText().toString().toLowerCase(Locale.ROOT).trim();
		currentSearchQueryButWithCasePreserved=searchEdit.getText().toString().trim();
		updateFilteredList();
		loadInstanceInfo(currentSearchQuery, false);
	}

	protected List<CatalogInstance> sortInstances(List<CatalogInstance> result){
		Map<Boolean, List<CatalogInstance>> byLang=result.stream().sorted(Comparator.comparingInt((CatalogInstance ci)->ci.lastWeekUsers).reversed()).collect(Collectors.groupingBy(ci->ci.approvalRequired));
		ArrayList<CatalogInstance> sortedList=new ArrayList<>();
		sortedList.addAll(byLang.getOrDefault(false, Collections.emptyList()));
		sortedList.addAll(byLang.getOrDefault(true, Collections.emptyList()));
		return sortedList;
	}

	protected abstract void updateFilteredList();

	protected void showProgressDialog(){
		dismissProgressDialog();
		Activity activity=getActivity();
		if(activity==null)
			return;
		instanceProgressDialog=M3LoadingDialog.showIndeterminate(
				activity,
				R.string.loading_instance,
				true,
				dialog->cancelLoadingInstanceInfo()
		);
	}

	protected boolean dismissProgressDialog(){
		if(instanceProgressDialog!=null){
			instanceProgressDialog.dismiss();
			instanceProgressDialog=null;
			return true;
		}
		return false;
	}

	protected void showInvalidDomainError(){
		Activity activity=getActivity();
		if(activity==null)
			return;
		new M3AlertDialogBuilder(activity)
				.setTitle(R.string.error)
				.setMessage(R.string.invalid_server_domain)
				.setPositiveButton(R.string.ok, null)
				.show();
	}

	private String getInvalidDomainErrorMessage(){
		Activity activity=getActivity();
		if(activity!=null)
			return activity.getString(R.string.invalid_server_domain);
		return "";
	}

	@Nullable
	protected String normalizeInstanceDomain(@Nullable String _domain){
		return normalizeInstanceDomain(_domain, redirects);
	}

	@Nullable
	protected String validateAndNormalizeDomain(@Nullable String rawDomain){
		return validateAndNormalizeDomain(rawDomain, redirects);
	}

	@Nullable
	static String normalizeInstanceDomain(@Nullable String rawDomain, @Nullable Map<String, String> redirects){
		if(rawDomain==null)
			return null;
		String trimmed=rawDomain.trim();
		if(trimmed.isEmpty())
			return null;
		if(trimmed.contains(":")){
			try{
				trimmed=new URI(trimmed).getRawAuthority();
			}catch(URISyntaxException x){
				return null;
			}
			if(trimmed==null || trimmed.isEmpty())
				return null;
		}
		String domain;
		try{
			domain=IDN.toASCII(trimmed.toLowerCase(Locale.ROOT));
		}catch(IllegalArgumentException x){
			return null;
		}
		if(domain==null || domain.isEmpty())
			return null;
		domain=domain.toLowerCase(Locale.ROOT);
		if(redirects!=null && redirects.containsKey(domain)){
			String redirected=redirects.get(domain);
			if(redirected!=null && !redirected.isEmpty())
				return redirected;
		}
		return domain;
	}

	@Nullable
	static String validateAndNormalizeDomain(@Nullable String rawDomain, @Nullable Map<String, String> redirects){
		String domain=normalizeInstanceDomain(rawDomain, redirects);
		if(domain==null || domain.isEmpty() || domain.indexOf('.')==-1)
			return null;
		if(domain.startsWith(".") || domain.endsWith(".") || domain.contains(".."))
			return null;
		try{
			URI uri=new URI("https://"+domain+"/api/v1/instance");
			String host=uri.getHost();
			if(host==null || host.isEmpty() || host.indexOf('.')==-1)
				return null;
			if(uri.getRawUserInfo()!=null || !"/api/v1/instance".equals(uri.getRawPath()) || uri.getRawQuery()!=null || uri.getRawFragment()!=null)
				return null;
		}catch(URISyntaxException x){
			return null;
		}
		return domain;
	}

	static SubmissionAction resolveSubmissionAction(
			@Nullable String validatedDomain,
			@NonNull Map<String, Instance> cache,
			@Nullable String loadingDomain){
		if(validatedDomain==null)
			return SubmissionAction.SHOW_INVALID_DOMAIN_ERROR;
		if(cache.containsKey(validatedDomain))
			return SubmissionAction.PROCEED_CACHED;
		if(validatedDomain.equals(loadingDomain))
			return SubmissionAction.SHOW_PROGRESS_AND_WAIT;
		return SubmissionAction.SHOW_PROGRESS_AND_LOAD;
	}

	static LoadPreflightAction resolveLoadPreflightAction(
			@Nullable String validatedDomain,
			@NonNull Map<String, Instance> cache,
			@Nullable String loadingDomain,
			boolean hasWaitingSubmission){
		if(validatedDomain==null)
			return hasWaitingSubmission ? LoadPreflightAction.INVALID_REPORT_ERROR : LoadPreflightAction.INVALID_SILENT;
		if(cache.containsKey(validatedDomain))
			return hasWaitingSubmission ? LoadPreflightAction.CACHE_HIT_PROCEED : LoadPreflightAction.CACHE_HIT_SILENT;
		if(validatedDomain.equals(loadingDomain))
			return LoadPreflightAction.ALREADY_LOADING;
		return LoadPreflightAction.START_LOAD;
	}

	protected void loadInstanceInfo(String _domain, boolean isFromRedirect){
		loadInstanceInfo(_domain, isFromRedirect, null);
	}

	protected void loadInstanceInfo(String _domain, boolean isFromRedirect, Consumer<Object> onError){
		String domain=validateAndNormalizeDomain(_domain);
		boolean hasWaitingSubmission=instanceProgressDialog!=null || onError!=null;
		LoadPreflightAction preflightAction=resolveLoadPreflightAction(domain, instancesCache, loadingInstanceDomain, hasWaitingSubmission);
		switch(preflightAction){
			case INVALID_SILENT -> {
				return;
			}
			case INVALID_REPORT_ERROR -> {
				boolean hadWaitingDialog=dismissProgressDialog();
				if(onError!=null){
					onError.accept(getInvalidDomainErrorMessage());
				}else if(hadWaitingDialog){
					showInvalidDomainError();
				}
				return;
			}
			case CACHE_HIT_SILENT, CACHE_HIT_PROCEED -> {
				boolean hadWaitingDialog=dismissProgressDialog();
				Instance cachedInstance=instancesCache.get(domain);
				boolean alreadyInList=false;
				for(CatalogInstance ci : filteredData){
					if(Objects.equals(ci.domain, domain) && ci!=fakeInstance){
						alreadyInList=true;
						break;
					}
				}
				if(!alreadyInList && cachedInstance!=null){
					CatalogInstance ci=cachedInstance.toCatalogInstance();
					if(!TextUtils.isEmpty(ci.domain)){
						filteredData.add(0, ci);
						if(adapter!=null)
							adapter.notifyItemInserted(0);
					}
				}
				if((hadWaitingDialog || onError!=null) && cachedInstance!=null){
					proceedWithAuthOrSignup(cachedInstance);
				}
				return;
			}
			case ALREADY_LOADING -> {
				return;
			}
			case START_LOAD -> {
				if(loadingInstanceDomain!=null){
					cancelLoadingInstanceRequests();
				}
			}
		}
		try{
			new URI("https://"+domain+"/api/v1/instance"); // Validate the host by trying to parse the URI
		}catch(URISyntaxException x){
			boolean hadWaitingDialog=dismissProgressDialog();
			if(onError!=null)
				onError.accept(getInvalidDomainErrorMessage());
			else if(hadWaitingDialog)
				showInvalidDomainError();
			if(fakeInstance!=null && getActivity()!=null){
				fakeInstance.description=getString(R.string.error);
				if(!filteredData.isEmpty() && filteredData.get(0)==fakeInstance){
					if(list.findViewHolderForAdapterPosition(1) instanceof BindableViewHolder<?> ivh){
						ivh.rebind();
					}
				}
			}
			return;
		}
		loadingInstanceDomain=domain;
		loadingInstanceRequest=AccountSessionManager.loadInstanceInfo(domain, new Callback<>(){
			@Override
			public void onSuccess(Instance result){
				loadingInstanceRequest=null;
				loadingInstanceDomain=null;
				onInstanceLoadSuccess(domain, result, onError);
			}

			@Override
			public void onError(ErrorResponse error){
				loadingInstanceRequest=null;
				if(!isFromRedirect && error instanceof MastodonErrorResponse me && me.httpStatus==404){
					fetchDomainFromHostMetaAndMaybeRetry(domain, error, onError);
					return;
				}
				loadingInstanceDomain=null;
				if(onError!=null){
					dismissProgressDialog();
					onError.accept(error);
				}else if(error instanceof MastodonErrorResponse me && me.httpStatus==401 && "This method requires an authenticated user".equals(me.error) && shouldAllowLimitedFederationInstances()){
					InstanceV1 instance=new InstanceV1();
					instance.title=domain;
					instance.description="";
					instance.version="unknown";
					instance.uri=domain;
					instance.email="";
					onInstanceLoadSuccess(domain, instance, onError);
				}else{
					showInstanceInfoLoadError(domain, error);
				}
				if(fakeInstance!=null && getActivity()!=null){
					fakeInstance.description=getString(R.string.error);
					if(filteredData.size()>0 && filteredData.get(0)==fakeInstance){
						if(list.findViewHolderForAdapterPosition(1) instanceof BindableViewHolder<?> ivh){
							ivh.rebind();
						}
					}
				}
			}
		});
	}

	private void onInstanceLoadSuccess(String domain, Instance result, Consumer<Object> onError){
		if(result instanceof InstanceV1 v1)
			v1.uri=domain; // needed for instances that use domain redirection
		else if(result instanceof InstanceV2 v2)
			v2.domain=domain;
		instancesCache.put(domain, result);
		boolean hadWaitingDialog=dismissProgressDialog();
		if(hadWaitingDialog || onError!=null)
			proceedWithAuthOrSignup(result);
		if(Objects.equals(domain, currentSearchQuery) || Objects.equals(currentSearchQuery, redirects.get(domain)) || Objects.equals(currentSearchQuery, redirectsInverse.get(domain))){
			boolean found=false;
			for(CatalogInstance ci:filteredData){
				if(ci.domain.equals(domain) && ci!=fakeInstance){
					found=true;
					break;
				}
			}
			if(!found){
				CatalogInstance ci=result.toCatalogInstance();
				if(TextUtils.isEmpty(ci.domain))
					return;
				if(filteredData.size()==1 && filteredData.get(0)==fakeInstance){
					filteredData.set(0, ci);
					adapter.notifyItemChanged(0);
				}else{
					filteredData.add(0, ci);
					adapter.notifyItemInserted(0);
				}
			}
		}
	}

	private void cancelLoadingInstanceRequests(){
		if(loadingInstanceRequest!=null){
			loadingInstanceRequest.cancel();
			loadingInstanceRequest=null;
		}
		if(loadingInstanceRedirectRequest!=null){
			loadingInstanceRedirectRequest.cancel();
			loadingInstanceRedirectRequest=null;
		}
		loadingInstanceDomain=null;
	}

	private void cancelLoadingInstanceInfo(){
		cancelLoadingInstanceRequests();
		dismissProgressDialog();
	}

	private void showInstanceInfoLoadError(String domain, Object error){
		if(dismissProgressDialog()){
			Activity activity=getActivity();
			if(activity==null)
				return;
			String additionalInfo;
			if(error instanceof MastodonErrorResponse me){
				additionalInfo="\n\n"+me.error;
			}else if(error instanceof Throwable t){
				additionalInfo="\n\n"+t.getLocalizedMessage();
			}else{
				additionalInfo="";
			}
			new M3AlertDialogBuilder(activity)
					.setTitle(R.string.error)
					.setMessage(getString(R.string.not_a_mastodon_instance, domain)+additionalInfo)
					.setPositiveButton(R.string.ok, null)
					.show();
		}
	}

	private void fetchDomainFromHostMetaAndMaybeRetry(String domain, Object origError, Consumer<Object> onError){
		String url="https://"+domain+"/.well-known/host-meta";
		Request req=new Request.Builder()
				.url(url)
				.build();
		loadingInstanceRedirectRequest=MastodonAPIController.getHttpClient().newCall(req);
		loadingInstanceRedirectRequest.enqueue(new okhttp3.Callback(){
			@Override
			public void onFailure(@NonNull Call call, @NonNull IOException e){
				loadingInstanceRedirectRequest=null;
				loadingInstanceDomain=null;
				Activity a=getActivity();
				if(a==null)
					return;
				a.runOnUiThread(()->{
					if(onError!=null){
						dismissProgressDialog();
						onError.accept(e);
					}else{
						showInstanceInfoLoadError(domain, e);
					}
				});
			}

			@Override
			public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException{
				loadingInstanceRedirectRequest=null;
				loadingInstanceDomain=null;
				Activity a=getActivity();
				if(a==null) {
					response.close();
					return;
				}
				try(response){
					if(!response.isSuccessful()){
						a.runOnUiThread(()->{
							String err=response.code()+" "+response.message();
							if(onError!=null){
								dismissProgressDialog();
								onError.accept(err);
							}else{
								showInstanceInfoLoadError(domain, err);
							}
						});
						return;
					}
					InputSource source=new InputSource(response.body().charStream());
					Document doc=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(source);
					NodeList list=doc.getElementsByTagName("Link");
					for(int i=0; i<list.getLength(); i++){
						if(list.item(i) instanceof Element el){
							String template=el.getAttribute("template");
							if("lrdd".equals(el.getAttribute("rel")) && !TextUtils.isEmpty(template) && template.contains("{uri}")){
								Uri uri=Uri.parse(template.replace("{uri}", "qwe"));
								String redirectDomain=validateAndNormalizeDomain(uri.getHost());
								if(redirectDomain!=null){
									redirects.put(domain, redirectDomain);
									redirectsInverse.put(redirectDomain, domain);
									a.runOnUiThread(()->loadInstanceInfo(redirectDomain, true, onError));
									return;
								}
							}
						}
					}
					a.runOnUiThread(()->{
						if(onError!=null){
							dismissProgressDialog();
							onError.accept(origError);
						}else{
							showInstanceInfoLoadError(domain, origError);
						}
					});
				}catch(Exception x){
					a.runOnUiThread(()->{
						if(onError!=null){
							dismissProgressDialog();
							onError.accept(x);
						}else{
							showInstanceInfoLoadError(domain, x);
						}
					});
				}
			}
		});
	}

	@Override
	public void onApplyWindowInsets(WindowInsets insets){
		super.onApplyWindowInsets(UiUtils.applyBottomInsetToFixedView(buttonBar, insets));
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		nextButton=view.findViewById(R.id.btn_next);
		nextButton.setOnClickListener(this::onNextClick);
		nextButton.setEnabled(chosenInstance!=null);
		buttonBar=view.findViewById(R.id.button_bar);
		setRefreshEnabled(false);
	}

	protected void onNextClick(View v){
		String domain=chosenInstance!=null ? validateAndNormalizeDomain(chosenInstance.domain) : null;
		SubmissionAction action=resolveSubmissionAction(domain, instancesCache, loadingInstanceDomain);
		switch(action){
			case SHOW_INVALID_DOMAIN_ERROR -> showInvalidDomainError();
			case PROCEED_CACHED -> proceedWithAuthOrSignup(instancesCache.get(domain));
			case SHOW_PROGRESS_AND_WAIT -> showProgressDialog();
			case SHOW_PROGRESS_AND_LOAD -> {
				showProgressDialog();
				loadInstanceInfo(domain, false);
			}
		}
	}

	protected boolean shouldAllowLimitedFederationInstances(){
		return false;
	}
}
