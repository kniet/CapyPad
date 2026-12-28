import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { AuthService } from '../auth/auth.service';
import { AvatarKind } from '../ui/avatar';

/** Someone as the settings show them. */
export interface Person {
  name: string;
  email: string;
  avatar: AvatarKind;
}

/** The logged-in person with their partner, if any. */
export interface Account extends Person {
  partner: Person | null;
}

type ApiAvatar = 'CAPY' | 'FOX';

interface ApiPerson {
  name: string;
  email: string;
  avatar: ApiAvatar;
}

interface ApiAccount extends ApiPerson {
  partner: ApiPerson | null;
}

/** The backend spells the animals as enum constants, the app in lower case. */
export function avatarOf(avatar: string): AvatarKind {
  return avatar === 'FOX' ? 'fox' : 'capy';
}

function personOf(person: ApiPerson): Person {
  return { name: person.name, email: person.email, avatar: avatarOf(person.avatar) };
}

function accountOf(account: ApiAccount): Account {
  return { ...personOf(account), partner: account.partner ? personOf(account.partner) : null };
}

/**
 * The account of the logged-in person behind `/api/account`: the avatar and the partner. Every call that changes it
 * rejects with the backend's error and leaves `account` as it was.
 */
@Injectable({ providedIn: 'root' })
export class AccountService {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.apiUrl}/api/account`;
  private readonly token = inject(AuthService).token;
  /** The account with the session it was read in. */
  private readonly current = signal<{ account: Account; token: string | null } | null>(null);

  /** The account as last read or changed, `null` until the first load of this session. */
  readonly account = computed(() => {
    const current = this.current();
    return current?.token === this.token() ? (current?.account ?? null) : null;
  });

  async load(): Promise<void> {
    this.store(await firstValueFrom(this.http.get<ApiAccount>(this.url)));
  }

  async setAvatar(kind: AvatarKind): Promise<void> {
    const avatar: ApiAvatar = kind === 'fox' ? 'FOX' : 'CAPY';
    this.store(await firstValueFrom(this.http.patch<ApiAccount>(this.url, { avatar })));
  }

  /** Links with whoever logged in with the address; the backend says why when it refuses. */
  async link(email: string): Promise<void> {
    this.store(
      await firstValueFrom(
        this.http.put<ApiAccount>(`${this.url}/partner`, { email: email.trim() }),
      ),
    );
  }

  /** Splits the pair; the backend takes every shared list back to its owner. */
  async unlink(): Promise<void> {
    await firstValueFrom(this.http.delete<void>(`${this.url}/partner`));
    this.current.update((current) =>
      current ? { ...current, account: { ...current.account, partner: null } } : current,
    );
  }

  private store(account: ApiAccount): void {
    this.current.set({ account: accountOf(account), token: this.token() });
  }
}
