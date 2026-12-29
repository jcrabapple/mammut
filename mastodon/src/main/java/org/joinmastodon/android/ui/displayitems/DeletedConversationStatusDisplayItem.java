package org.joinmastodon.android.ui.displayitems;

import android.app.Activity;
import android.content.Context;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import org.joinmastodon.android.R;

/**
 * Placeholder row rendered beneath the participant header when a Direct Messages
 * conversation has {@code lastStatus == null}, exposing localized copy and a delete control.
 */
public class DeletedConversationStatusDisplayItem extends StatusDisplayItem{
	public final Runnable deleteAction;

	public DeletedConversationStatusDisplayItem(String parentID, Callbacks callbacks, Context context, Runnable deleteAction){
		super(parentID, callbacks, context);
		this.deleteAction=deleteAction;
	}

	@Override
	public Type getType(){
		return Type.DELETED_CONVERSATION;
	}

	public static class Holder extends StatusDisplayItem.Holder<DeletedConversationStatusDisplayItem>{
		private final TextView text;
		private final Button deleteButton;

		public Holder(Activity activity, ViewGroup parent){
			super(activity, R.layout.display_item_deleted_conversation, parent);
			text=findViewById(R.id.text);
			deleteButton=findViewById(R.id.btn_delete);
			deleteButton.setOnClickListener(v->{
				if(item!=null && item.deleteAction!=null)
					item.deleteAction.run();
			});
		}

		@Override
		public void onBind(DeletedConversationStatusDisplayItem item){
			text.setText(R.string.conversation_last_message_deleted);
			deleteButton.setText(R.string.delete);
			deleteButton.setEnabled(item.deleteAction!=null);
		}
	}
}
