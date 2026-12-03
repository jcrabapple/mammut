package org.joinmastodon.android.api.requests.accounts;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.model.Account;

public class GetOwnAccount extends MastodonAPIRequest<Account>{
	public GetOwnAccount(){
		this(false);
	}

	/**
	 * @param allowNonfunctional MAMMUT: Mastodon 5.0 {@code allow_nonfunctional=true} query parameter
	 *                           so newly signed-up accounts pending email confirmation or moderator
	 *                           approval still return their {@link Account} and {@link Account.State}.
	 */
	public GetOwnAccount(boolean allowNonfunctional){
		super(HttpMethod.GET, "/accounts/verify_credentials", Account.class);
		if(allowNonfunctional)
			addQueryParameter("allow_nonfunctional", "true");
	}
}
