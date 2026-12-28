import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { Router } from '@angular/router';
import { plural } from '../ui/plural';
import { UpNavigation } from '../ui/up-navigation';
import { AccountService } from '../account/account.service';
import { AuthService } from '../auth/auth.service';
import { NotesService } from '../notes/notes.service';
import { ConnectionService, isOffline } from '../offline/connection.service';
import { OfflineBar } from '../offline/offline-bar';
import { OfflineStore } from '../offline/offline-store';
import { SyncService } from '../offline/sync.service';
import { AppVersionService } from '../ui/app-version.service';
import { Avatar, AvatarKind } from '../ui/avatar';
import { problemMessage } from '../ui/problem';
import { Ripple } from '../ui/ripple';
import { SubHeader } from '../ui/sub-header';
import { Switch } from '../ui/switch';
import { THEMES, ThemeService } from '../ui/theme.service';
import { ToastService } from '../ui/toast.service';
import { ListSettingsService } from './list-settings.service';

const ANIMALS: readonly { kind: AvatarKind; label: string }[] = [
  { kind: 'capy', label: 'Kapibara' },
  { kind: 'fox', label: 'Lis' },
];

const FAILED = 'Coś poszło nie tak. Spróbuj ponownie.';

/** "1 wspólna lista", "3 wspólne listy", "5 wspólnych list": the shared lists under the partner. */
export function sharedLists(count: number): string {
  return `${count} ${plural(count, 'wspólna lista', 'wspólne listy', 'wspólnych list')}`;
}

/** "3 niewysłane zmiany przepadną.": what signing out now would lose. */
export function lostChanges(count: number): string {
  const verb = plural(count, 'przepadnie', 'przepadną', 'przepadnie');
  return `${count} ${plural(count, 'niewysłana zmiana', 'niewysłane zmiany', 'niewysłanych zmian')} ${verb}.`;
}

/**
 * The settings of the design (`isSettings`): the list switches kept on the phone, the way to the categories, the
 * partner (link by e-mail or the connected partner with unlinking), the avatar, the theme and signing out. Without
 * network the partner and the avatar are locked; signing out asks first when it would lose ticks not sent yet.
 */
@Component({
  selector: 'app-settings-page',
  imports: [Avatar, OfflineBar, Ripple, SubHeader, Switch],
  host: { class: 'screen' },
  template: `
    <app-sub-header title="Ustawienia" (back)="goHome()" />
    <app-offline-bar />
    <main class="content scroll-area">
      <section class="group">
        <div class="group-title">Listy</div>
        <div class="card">
          @for (toggle of toggles; track toggle.label) {
            <div class="row">
              <div class="row-text">
                <div>{{ toggle.label }}</div>
                <div class="row-desc">{{ toggle.description }}</div>
              </div>
              <app-switch
                [checked]="toggle.on()"
                [label]="toggle.label"
                (toggled)="toggle.set($event)"
              />
            </div>
          }
        </div>
      </section>

      <section class="group">
        <div class="group-title">Organizacja</div>
        <button
          type="button"
          class="card row nav"
          aria-label="Kategorie i kolejność"
          (click)="openCategories()"
        >
          <span class="row-text">
            <span>Kategorie i kolejność</span>
            <span class="row-desc">Ułóż jak alejki w swoim sklepie</span>
          </span>
          <span class="chevron" aria-hidden="true">›</span>
        </button>
      </section>

      <section class="group">
        <div class="group-title">Współdzielenie</div>
        @if (accounts.account(); as me) {
          @if (me.partner; as partner) {
            <div class="card">
              <div class="row">
                <app-avatar [kind]="partner.avatar" [size]="36" />
                <div class="row-text">
                  <div class="partner">{{ partner.name }}</div>
                  <div class="row-desc">
                    {{ partner.email }}
                    @if (sharedCount(); as shared) {
                      · {{ shared }}
                    }
                  </div>
                </div>
                <span class="connected">Połączono</span>
              </div>
              @if (confirming()) {
                <div class="row">
                  <div class="row-text">
                    <div>Rozłączyć?</div>
                    <div class="row-desc">Wspólne listy wrócą do właścicieli.</div>
                  </div>
                  <button
                    type="button"
                    class="text-button danger"
                    [disabled]="offline()"
                    (click)="unlink()"
                  >
                    Rozłącz
                  </button>
                  <button type="button" class="text-button" (click)="confirming.set(false)">
                    Anuluj
                  </button>
                </div>
              } @else {
                <button
                  type="button"
                  class="row danger"
                  [disabled]="offline()"
                  (click)="confirming.set(true)"
                >
                  Rozłącz
                </button>
              }
            </div>
          } @else {
            <form class="card" (submit)="link($event)">
              <div class="row">
                <div class="row-text">
                  <div>Połącz się z partnerem</div>
                  <div class="row-desc">
                    Wpisz e-mail drugiej osoby. Musi raz zalogować się do Capypad.
                  </div>
                </div>
              </div>
              <div class="row">
                <input
                  type="email"
                  autocomplete="email"
                  placeholder="E-mail partnera"
                  aria-label="E-mail partnera"
                  [value]="email()"
                  [disabled]="offline()"
                  (input)="email.set($any($event.target).value)"
                />
                <button
                  type="submit"
                  class="pill"
                  appRipple
                  [disabled]="busy() || offline() || !email().trim()"
                >
                  Połącz
                </button>
              </div>
            </form>
          }
        } @else if (offline()) {
          <div class="card">
            <div class="row row-desc">Widoczne po połączeniu z internetem</div>
          </div>
        }
      </section>

      <section class="group">
        <div class="group-title">Awatar</div>
        <div class="card" role="radiogroup" aria-label="Awatar">
          @for (animal of animals; track animal.kind) {
            <button
              type="button"
              class="row"
              role="radio"
              [attr.aria-label]="animal.label"
              [attr.aria-checked]="accounts.account()?.avatar === animal.kind"
              [disabled]="offline()"
              (click)="pick(animal.kind)"
            >
              <app-avatar [kind]="animal.kind" [size]="36" />
              <span class="row-text" [class.strong]="accounts.account()?.avatar === animal.kind">
                {{ animal.label }}
              </span>
              @if (accounts.account()?.avatar === animal.kind) {
                <span class="check" aria-hidden="true">✓</span>
              }
            </button>
          }
        </div>
      </section>

      <section class="group">
        <div class="group-title">Wygląd</div>
        <div class="card" role="radiogroup" aria-label="Motyw">
          @for (option of themeOptions; track option.name) {
            <button
              type="button"
              class="row"
              role="radio"
              [attr.aria-label]="'Motyw ' + option.label"
              [attr.aria-checked]="themes.theme() === option.name"
              (click)="themes.set(option.name)"
            >
              <span class="row-text">
                <span [class.strong]="themes.theme() === option.name">{{ option.label }}</span>
                <span class="row-desc">{{ option.description }}</span>
              </span>
              @if (themes.theme() === option.name) {
                <span class="check" aria-hidden="true">✓</span>
              }
            </button>
          }
        </div>
      </section>

      <section class="group">
        <div class="group-title">Konto</div>
        <div class="card">
          @if (losing()) {
            <div class="row">
              <div class="row-text">
                <div>Wylogować mimo to?</div>
                <div class="row-desc">{{ lost() }}</div>
              </div>
              <button type="button" class="text-button danger" (click)="leave()">Wyloguj</button>
              <button type="button" class="text-button" (click)="asking.set(false)">Anuluj</button>
            </div>
          } @else {
            <button type="button" class="row danger" [disabled]="leaving()" (click)="signOut()">
              {{ leaving() ? 'Wysyłanie zmian…' : 'Wyloguj' }}
            </button>
          }
        </div>
      </section>

      <div class="version">{{ version() }}</div>
    </main>
  `,
  styles: `
    .content {
      display: flex;
      flex-direction: column;
      gap: 22px;
      padding: 0 16px calc(env(safe-area-inset-bottom) + 40px);
    }
    .strong {
      font-weight: 700;
    }
    .partner {
      font-weight: 600;
    }
    .nav {
      padding: 14px;
      background: var(--surface);
    }
    .chevron {
      font-size: 22px;
      color: var(--sub2);
    }
    .connected {
      font-size: 12px;
      font-weight: 700;
      color: var(--accent);
    }
    .danger {
      color: var(--danger);
    }
    .row:disabled,
    .text-button:disabled,
    input:disabled {
      opacity: var(--disabled-opacity);
      cursor: default;
    }
    .text-button {
      flex: none;
      border: none;
      background: none;
      min-width: 44px;
      min-height: 44px;
      margin: -6px 0;
      padding: 0 8px;
      font-size: 15px;
      font-weight: 700;
      cursor: pointer;
    }
    .text-button + .text-button {
      margin-left: 4px;
    }
    input {
      flex: 1;
      min-width: 0;
      height: 46px;
      padding: 0 16px;
      border: 1px solid var(--line);
      border-radius: var(--input-r);
      background: var(--surface2);
      font-size: 16px;
      outline: none;
    }
    .pill {
      flex: none;
      height: 46px;
      padding: 0 18px;
      border: none;
      border-radius: var(--input-r);
      background: var(--accent);
      color: var(--accent-ink);
      font-weight: 700;
      cursor: pointer;
    }
    .pill:disabled {
      opacity: var(--disabled-opacity);
      cursor: default;
    }
    .check {
      color: var(--accent);
      font-weight: 800;
    }
    .version {
      text-align: center;
      font-size: 12px;
      color: var(--sub2);
    }
  `,
})
export class SettingsPage {
  protected readonly accounts = inject(AccountService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly upNavigation = inject(UpNavigation);
  private readonly toasts = inject(ToastService);
  private readonly lists = inject(ListSettingsService);
  private readonly notes = inject(NotesService);
  private readonly sync = inject(SyncService);
  private readonly store = inject(OfflineStore);
  protected readonly offline = inject(ConnectionService).offline;
  protected readonly themes = inject(ThemeService);
  protected readonly version = inject(AppVersionService).label;

  protected readonly animals = ANIMALS;
  protected readonly themeOptions = THEMES;
  protected readonly email = signal('');
  protected readonly busy = signal(false);
  protected readonly confirming = signal(false);
  /** The person asked to sign out, and the ticks not sent yet are on their way. */
  protected readonly leaving = signal(false);
  /** They could not be sent: signing out now needs a confirmation. */
  protected readonly asking = signal(false);
  protected readonly losing = computed(() => this.asking() && this.store.unsent().size > 0);
  protected readonly lost = computed(() => lostChanges(this.store.unsent().size));

  /** The switches of the "Listy" section, stored on the phone as the lists read them. */
  protected readonly toggles = [
    {
      label: 'Automatyczne kategorie',
      description: 'Mleko samo trafi do Nabiału',
      on: this.lists.autoCategories,
      set: (on: boolean) => this.lists.setAutoCategories(on),
    },
    {
      label: 'Scalaj duplikaty',
      description: '„jajko” i „jajka” to jedna pozycja',
      on: this.lists.merge,
      set: (on: boolean) => this.lists.setMerge(on),
    },
    {
      label: 'Odhaczone na dół',
      description: 'Zebrane w osobnej grupie',
      on: this.lists.doneBottom,
      set: (on: boolean) => this.lists.setDoneBottom(on),
    },
  ];

  /** The shared lists under the partner, once the lists are known. */
  protected readonly sharedCount = computed(() => {
    const summaries = this.notes.summaries();
    return summaries ? sharedLists(summaries.filter((note) => note.shared).length) : null;
  });

  constructor() {
    void this.lists.load();
    // On entering, and again when the network is back.
    effect(() => {
      if (!this.offline()) {
        untracked(() => void this.load());
      }
    });
  }

  private async load(): Promise<void> {
    // The count of shared lists is a garnish: without it the partner row shows the address alone.
    this.notes.load().catch(() => undefined);
    try {
      await this.accounts.load();
    } catch (error) {
      if (isOffline(error)) {
        return; // The bar says so.
      }
      this.toasts.show(problemMessage(error, FAILED));
    }
  }

  protected goHome(): void {
    this.upNavigation.up('/');
  }

  protected openCategories(): void {
    void this.router.navigateByUrl('/settings/categories');
  }

  protected async link(event: Event): Promise<void> {
    event.preventDefault();
    if (this.busy() || !this.email().trim()) {
      return;
    }
    await this.changePeople(async () => {
      await this.accounts.link(this.email());
      this.email.set('');
      this.toasts.show(`Połączono z: ${this.accounts.account()?.partner?.name ?? ''}`);
    });
  }

  protected async unlink(): Promise<void> {
    await this.changePeople(async () => {
      await this.accounts.unlink();
      this.confirming.set(false);
      this.toasts.show('Rozłączono');
    });
  }

  protected async pick(kind: AvatarKind): Promise<void> {
    if (this.accounts.account()?.avatar === kind) {
      return;
    }
    await this.changePeople(() => this.accounts.setAvatar(kind));
  }

  /** Signs out once the unsent ticks are sent; when they cannot be, the person decides. */
  protected async signOut(): Promise<void> {
    if (this.leaving()) {
      return;
    }
    if (this.store.unsent().size > 0) {
      this.leaving.set(true);
      await this.sync.flush(true);
      this.leaving.set(false);
      if (!this.auth.signedIn()) {
        return; // The session ended meanwhile, and the login screen is on its way.
      }
      if (this.store.unsent().size > 0) {
        this.asking.set(true);
        return;
      }
    }
    await this.leave();
  }

  protected async leave(): Promise<void> {
    await this.auth.signOut();
    // Replacing the settings: back on the login screen must not lead into the signed-out app.
    await this.router.navigateByUrl('/login', { replaceUrl: true });
  }

  /**
   * Changes the partner or the avatar, one change at a time; a refusal shows the backend's message and leaves the screen
   * as it was. The stored lists name the people, so they are loaded again, to be right at once and without network.
   */
  private async changePeople(change: () => Promise<void>): Promise<void> {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    try {
      await change();
      void this.sync.refreshAll();
    } catch (error) {
      this.toasts.show(problemMessage(error, FAILED));
    } finally {
      this.busy.set(false);
    }
  }
}
