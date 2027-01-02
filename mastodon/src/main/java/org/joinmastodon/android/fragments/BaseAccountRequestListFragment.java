package org.joinmastodon.android.fragments;

import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.HeaderPaginationRequest;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.HeaderPaginationList;
import org.joinmastodon.android.model.viewmodel.AccountViewModel;
import org.joinmastodon.android.ui.DividerItemDecoration;
import org.joinmastodon.android.ui.OutlineProviders;

import java.util.HashMap;
import java.util.Objects;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.api.SimpleCallback;
import me.grishka.appkit.imageloader.ImageLoaderRecyclerAdapter;
import me.grishka.appkit.imageloader.ImageLoaderViewHolder;
import me.grishka.appkit.imageloader.requests.ImageLoaderRequest;
import me.grishka.appkit.utils.BindableViewHolder;
import me.grishka.appkit.views.UsableRecyclerView;

public abstract class BaseAccountRequestListFragment<T> extends MastodonRecyclerFragment<T>{
	protected String accountID;
	protected String maxID;
	protected HashMap<String, AccountViewModel> accountViewModels=new HashMap<>();
	protected View endMark;
	protected RequestListAdapter adapter;

	public BaseAccountRequestListFragment(){
		super(50);
	}

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		accountID=getArguments().getString("account");
		setTitle(getTitleRes());
		loadData();
	}

	@Override
	protected void doLoadData(int offset, int count){
		if(!refreshing && endMark!=null)
			endMark.setVisibility(View.GONE);
		currentRequest=createLoadRequest(offset==0 ? null : maxID, count)
				.setCallback(new SimpleCallback<>(this){
					@Override
					public void onSuccess(HeaderPaginationList<T> result){
						if(data.isEmpty() || refreshing)
							accountViewModels.clear();
						maxID=result.getNextPageMaxID();
						for(T item : result){
							Account acc=getAccount(item);
							accountViewModels.put(acc.id, new AccountViewModel(acc, accountID, false, getActivity()));
						}
						onDataLoaded(result, !TextUtils.isEmpty(maxID));
						if(endMark!=null)
							endMark.setVisibility(TextUtils.isEmpty(maxID) ? View.VISIBLE : View.GONE);
					}
				})
				.exec(accountID);
	}

	@Override
	protected RecyclerView.Adapter<?> getAdapter(){
		return adapter=new RequestListAdapter();
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		list.addItemDecoration(new DividerItemDecoration(getActivity(), R.attr.colorM3OutlineVariant, 1, 0, 0, vh->vh instanceof BaseAccountRequestListFragment<?>.BaseRequestViewHolder).setDrawBelowLastItem(true));
	}

	@Override
	protected View onCreateFooterView(LayoutInflater inflater){
		View v=inflater.inflate(R.layout.load_more_with_end_mark, null);
		endMark=v.findViewById(R.id.end_mark);
		endMark.setVisibility(View.GONE);
		return v;
	}

	@StringRes
	protected abstract int getTitleRes();

	protected abstract HeaderPaginationRequest<T> createLoadRequest(@Nullable String maxID, int count);

	protected abstract Account getAccount(T item);

	@StringRes
	protected abstract int getAcceptButtonContentDescriptionRes();

	@StringRes
	protected abstract int getRejectButtonContentDescriptionRes();

	protected void bindBadge(TextView badge, T item){
		badge.setVisibility(View.GONE);
	}

	protected abstract void onItemClick(T item);

	protected abstract void onAcceptClick(T item, BaseRequestViewHolder holder);

	protected abstract void onRejectClick(T item, BaseRequestViewHolder holder);

	protected class RequestListAdapter extends UsableRecyclerView.Adapter<BaseRequestViewHolder> implements ImageLoaderRecyclerAdapter{
		public RequestListAdapter(){
			super(imgLoader);
		}

		@NonNull
		@Override
		public BaseRequestViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType){
			return new BaseRequestViewHolder();
		}

		@Override
		public int getItemCount(){
			return data.size();
		}

		@Override
		public void onBindViewHolder(BaseRequestViewHolder holder, int position){
			holder.bind(data.get(position));
			super.onBindViewHolder(holder, position);
		}

		@Override
		public int getImageCountForItem(int position){
			return Objects.requireNonNull(accountViewModels.get(getAccount(data.get(position)).id)).emojiHelper.getImageCount()+1;
		}

		@Override
		public ImageLoaderRequest getImageRequest(int position, int image){
			AccountViewModel model=Objects.requireNonNull(accountViewModels.get(getAccount(data.get(position)).id));
			return switch(image){
				case 0 -> model.avaRequest;
				default -> model.emojiHelper.getImageRequest(image-1);
			};
		}
	}

	protected class BaseRequestViewHolder extends BindableViewHolder<T> implements ImageLoaderViewHolder, UsableRecyclerView.Clickable{
		protected final TextView name, username, badge;
		protected final ImageView ava;
		protected final ImageButton accept, reject;

		public BaseRequestViewHolder(){
			super(getActivity(), R.layout.item_account_request, list);
			name=findViewById(R.id.name);
			username=findViewById(R.id.username);
			badge=findViewById(R.id.badge);
			ava=findViewById(R.id.ava);
			accept=findViewById(R.id.btn_accept);
			reject=findViewById(R.id.btn_reject);
			ava.setOutlineProvider(OutlineProviders.roundedRect(8));
			ava.setClipToOutline(true);
			accept.setContentDescription(getString(getAcceptButtonContentDescriptionRes()));
			reject.setContentDescription(getString(getRejectButtonContentDescriptionRes()));
			accept.setOnClickListener(v->onAcceptClick(item, this));
			reject.setOnClickListener(v->onRejectClick(item, this));
		}

		@Override
		public void onBind(T item){
			Account acc=getAccount(item);
			AccountViewModel model=Objects.requireNonNull(accountViewModels.get(acc.id));
			name.setText(model.parsedName);
			username.setText(acc.getDisplayUsername());
			setButtonsEnabled(true);
			bindBadge(badge, item);
		}

		@Override
		public void setImage(int index, Drawable image){
			if(index==0){
				if(image==null)
					ava.setImageResource(R.drawable.image_placeholder);
				else
					ava.setImageDrawable(image);
			}else{
				AccountViewModel model=Objects.requireNonNull(accountViewModels.get(getAccount(item).id));
				model.emojiHelper.setImageDrawable(index-1, image);
				name.invalidate();
			}
		}

		@Override
		public void onClick(){
			onItemClick(item);
		}

		public void setButtonsEnabled(boolean enabled){
			accept.setEnabled(enabled);
			reject.setEnabled(enabled);
		}
	}
}
