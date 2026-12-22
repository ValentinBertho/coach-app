import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  OnInit,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subject, debounceTime, distinctUntilChanged, switchMap, of, catchError } from 'rxjs';
import {
  InboxContactKind,
  InboxContactOption,
  InboxDetail,
  InboxFilter,
  InboxMessage,
  InboxStatus,
  InboxSummary,
  RelationTemplate,
} from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { ConfirmService } from '../../core/services/confirm.service';
import { ToastService } from '../../core/services/toast.service';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { fillTemplate } from './admin-relation-panel.component';

/** Destinataire choisi pour un nouveau message. */
interface Recipient {
  kind: 'USER' | 'REQUEST' | 'EMAIL';
  id: string | null;
  name: string | null;
  email: string;
  label: string;
}

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;

const KIND_LABEL: Record<InboxContactKind, string> = {
  COACH: 'Coach',
  ATHLETE: 'Athlète',
  ADMIN: 'Admin',
  REQUEST: 'Demande',
  CONTACT: 'Contact',
};

/** Initiales d'un nom, ou de l'adresse à défaut. */
export function initials(name: string | null | undefined, email: string): string {
  const source = (name ?? '').trim() || email.split('@')[0];
  const parts = source.split(/[\s._-]+/).filter(Boolean);
  return ((parts[0]?.[0] ?? '') + (parts.length > 1 ? parts[parts.length - 1][0] : '')).toUpperCase() || '?';
}

/**
 * Messagerie de l'administration : échanger avec les coachs, les athlètes, les auteurs de
 * demandes de club et les prospects <b>depuis l'adresse Darilab</b>.
 *
 * <p>Deux volets, comme une messagerie : les fils à gauche, le fil ouvert à droite. Un fil par
 * contact ; chaque fil a sa propre adresse de réponse, si bien que la réponse du contact revient
 * ici, dans le bon fil. Sur téléphone, un seul volet à la fois.</p>
 *
 * <p>On y arrive aussi depuis une fiche : {@code ?user=…}, {@code ?request=…} ou {@code ?email=…}
 * ouvrent le fil existant, ou un nouveau message déjà adressé.</p>
 */
@Component({
  selector: 'app-admin-inbox',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, FormsModule, RouterLink, IconComponent],
  template: `
    <section class="page-header aix-head">
      <div>
        <h1 class="display-sm">Messagerie</h1>
        <p class="subtitle">
          Échangez avec vos coachs, athlètes, demandes et prospects depuis l'adresse Darilab.
        </p>
      </div>
      @if (status(); as s) {
        <div class="aix-status" data-testid="inbox-status">
          <span class="aix-status__line">
            <app-icon name="send" [size]="14" /> <span>Envoi depuis <strong>{{ s.from || 'l\\'adresse des e-mails de l\\'app' }}</strong></span>
            @if (!s.sendEnabled) { <span class="badge badge-warning">envoi désactivé</span> }
          </span>
          @if (s.inboundEnabled) {
            <span class="aix-status__line aix-status__line--ok">
              <app-icon name="check" [size]="14" /> Les réponses arrivent ici
            </span>
          } @else {
            <span class="aix-status__line aix-status__line--warn">
              <app-icon name="info" [size]="14" />
              <span>Réception non configurée : les réponses vont à {{ s.fallbackReplyTo || 'l\\'adresse d\\'envoi' }}</span>
            </span>
          }
        </div>
      }
    </section>

    <div class="aix card" [class.aix--thread]="mobilePane() === 'thread'">
      <!-- Volet gauche : les fils -->
      <aside class="aix-list" aria-label="Conversations">
        <div class="aix-list__top">
          <button type="button" class="btn btn-primary aix-new" (click)="newMessage()" data-testid="inbox-new">
            <app-icon name="mail-plus" [size]="16" /> Nouveau message
          </button>
          <label class="sr-only" for="aix-q">Rechercher</label>
          <div class="aix-search">
            <app-icon name="search" [size]="15" />
            <input id="aix-q" class="form-control" type="search" placeholder="Nom, adresse, sujet…"
                   [ngModel]="query()" (ngModelChange)="search($event)" />
          </div>
          <div class="aix-filters" role="tablist" aria-label="Filtrer">
            @for (f of filters; track f.key) {
              <button type="button" role="tab" class="aix-filter" [class.aix-filter--on]="filter() === f.key"
                      [attr.aria-selected]="filter() === f.key" (click)="setFilter(f.key)">{{ f.label }}</button>
            }
          </div>
        </div>

        @if (listFailed()) {
          <p class="field-hint aix-pad">Les conversations n'ont pas pu être chargées.</p>
        } @else if (conversations(); as list) {
          @if (list.length) {
            <ul class="aix-items">
              @for (c of list; track c.id) {
                <li>
                  <button type="button" class="aix-item" [class.aix-item--on]="selectedId() === c.id"
                          [class.aix-item--unread]="c.unread > 0" (click)="select(c.id)">
                    <span class="aix-avatar" [attr.data-kind]="c.contact.kind">{{ initialsOf(c.contact.name, c.contact.email) }}</span>
                    <span class="aix-item__main">
                      <span class="aix-item__row">
                        <span class="aix-item__name">{{ c.contact.name || c.contact.email }}</span>
                        <span class="aix-item__date">{{ c.lastMessageAt | date: dateFormat(c.lastMessageAt) }}</span>
                      </span>
                      <span class="aix-item__row">
                        <span class="aix-kind" [attr.data-kind]="c.contact.kind">{{ kindLabel(c.contact.kind) }}</span>
                        <span class="aix-item__subject">{{ c.subject || '(sans sujet)' }}</span>
                      </span>
                      <span class="aix-item__preview">
                        @if (c.lastDirection === 'OUT') { <span class="aix-you">Vous :</span> }
                        {{ c.preview }}
                      </span>
                    </span>
                    @if (c.unread > 0) { <span class="aix-dot" [attr.aria-label]="c.unread + ' non lu(s)'">{{ c.unread }}</span> }
                  </button>
                </li>
              }
            </ul>
          } @else {
            <div class="aix-empty-list">
              <app-icon name="inbox" [size]="28" />
              <p>{{ emptyListText() }}</p>
            </div>
          }
        } @else {
          <p class="field-hint aix-pad">Chargement…</p>
        }
      </aside>

      <!-- Volet droit : le fil ouvert, ou un nouveau message -->
      <section class="aix-pane" aria-live="polite">
        @if (composing()) {
          <form class="aix-compose" (ngSubmit)="sendNew()" data-testid="inbox-compose">
            <header class="aix-pane__hd">
              <button type="button" class="btn btn-ghost btn-sm aix-back" (click)="back()" aria-label="Retour aux conversations">
                <app-icon name="arrow-left" [size]="16" />
              </button>
              <h2 class="aix-h2">Nouveau message</h2>
            </header>

            <div class="aix-field">
              <label for="aix-to">À</label>
              @if (recipient(); as r) {
                <div class="aix-recipient">
                  <span class="aix-avatar aix-avatar--sm" [attr.data-kind]="r.kind === 'REQUEST' ? 'REQUEST' : r.kind === 'EMAIL' ? 'CONTACT' : 'COACH'">
                    {{ initialsOf(r.name, r.email) }}
                  </span>
                  <span class="aix-recipient__txt">
                    <strong>{{ r.name || r.email }}</strong>
                    <span class="field-hint">{{ r.email }} · {{ r.label }}</span>
                  </span>
                  <button type="button" class="btn btn-ghost btn-sm" (click)="clearRecipient()" aria-label="Changer de destinataire">
                    <app-icon name="x" [size]="14" />
                  </button>
                </div>
                @if (r.kind === 'EMAIL') {
                  <input class="form-control" name="toName" maxlength="160" placeholder="Nom (facultatif)"
                         [(ngModel)]="toName" aria-label="Nom du destinataire" />
                }
              } @else {
                <div class="aix-combo">
                  <input id="aix-to" #toInput class="form-control" name="to" autocomplete="off"
                         placeholder="Un coach, un athlète, une demande de club, ou une adresse e-mail"
                         [ngModel]="toQuery()" (ngModelChange)="searchContacts($event)"
                         (keydown.enter)="$event.preventDefault(); pickFirst()" />
                  @if (toQuery().trim().length >= 2) {
                    <ul class="aix-options" role="listbox">
                      @for (o of contactOptions(); track o.kind + o.id) {
                        <li role="option">
                          <button type="button" (click)="pick(o)">
                            <span class="aix-avatar aix-avatar--sm" [attr.data-kind]="o.kind === 'REQUEST' ? 'REQUEST' : 'COACH'">{{ initialsOf(o.name, o.email) }}</span>
                            <span><strong>{{ o.name || o.email }}</strong><span class="field-hint">{{ o.email }} · {{ o.label }}</span></span>
                          </button>
                        </li>
                      }
                      @if (typedEmail(); as e) {
                        <li role="option">
                          <button type="button" (click)="pickEmail(e)">
                            <span class="aix-avatar aix-avatar--sm" data-kind="CONTACT"><app-icon name="mail" [size]="13" /></span>
                            <span><strong>Écrire à {{ e }}</strong><span class="field-hint">Adresse libre (prospect, partenaire…)</span></span>
                          </button>
                        </li>
                      }
                      @if (!contactOptions().length && !typedEmail()) {
                        <li class="field-hint aix-options__none">Aucun compte ni demande. Tapez une adresse complète pour écrire à quelqu'un d'autre.</li>
                      }
                    </ul>
                  }
                </div>
              }
            </div>

            <div class="aix-templates" role="group" aria-label="Modèle">
              <span class="field-hint">Modèle :</span>
              @for (t of templates(); track t.key) {
                <button type="button" class="btn btn-sm" [class.btn-primary]="template() === t.key"
                        [class.btn-ghost]="template() !== t.key" (click)="useTemplate(t)">{{ t.label }}</button>
              }
            </div>
            <label class="sr-only" for="aix-subject">Sujet</label>
            <input id="aix-subject" class="form-control" name="subject" maxlength="200" placeholder="Sujet"
                   [(ngModel)]="subject" required />
            <label class="sr-only" for="aix-body">Message</label>
            <textarea id="aix-body" class="form-control aix-body" name="body" rows="12" maxlength="20000"
                      placeholder="Votre message" [(ngModel)]="body" required
                      (keydown.control.enter)="sendNew()" (keydown.meta.enter)="sendNew()"></textarea>
            <div class="aix-compose__foot">
              <span class="field-hint">Envoyé depuis {{ status()?.from || 'l\\'adresse Darilab' }}, avec le gabarit Darilab. Ctrl + Entrée pour envoyer.</span>
              <button type="button" class="btn btn-ghost" (click)="cancelCompose()">Annuler</button>
              <button type="submit" class="btn btn-primary" [disabled]="busy() || !recipient() || !subject.trim() || !body.trim()">
                <app-icon name="send" [size]="15" /> {{ busy() ? 'Envoi…' : 'Envoyer' }}
              </button>
            </div>
          </form>
        } @else if (thread(); as t) {
          <header class="aix-pane__hd aix-thread-hd">
            <button type="button" class="btn btn-ghost btn-sm aix-back" (click)="back()" aria-label="Retour aux conversations">
              <app-icon name="arrow-left" [size]="16" />
            </button>
            <span class="aix-avatar" [attr.data-kind]="t.contact.kind">{{ initialsOf(t.contact.name, t.contact.email) }}</span>
            <div class="aix-thread-hd__who">
              <h2 class="aix-h2">{{ t.contact.name || t.contact.email }}</h2>
              <span class="field-hint">{{ t.contact.email }} · {{ t.contact.label }}</span>
            </div>
            <div class="aix-thread-hd__actions">
              @if (t.contact.userId) {
                <a class="btn btn-ghost btn-sm" [routerLink]="['/admin/users', t.contact.userId]">
                  <app-icon name="user-round" [size]="15" /><span class="aix-hide-sm"> Fiche</span>
                </a>
              } @else if (t.contact.clubRequestId) {
                <a class="btn btn-ghost btn-sm" routerLink="/admin/club-requests">
                  <app-icon name="door-open" [size]="15" /><span class="aix-hide-sm"> Demande</span>
                </a>
              }
              @if (t.status === 'OPEN') {
                <button type="button" class="btn btn-ghost btn-sm" (click)="archive(t, 'ARCHIVED')" title="Archiver">
                  <app-icon name="archive" [size]="15" /><span class="aix-hide-sm"> Archiver</span>
                </button>
              } @else {
                <button type="button" class="btn btn-ghost btn-sm" (click)="archive(t, 'OPEN')" title="Remettre dans la boîte">
                  <app-icon name="archive-restore" [size]="15" /><span class="aix-hide-sm"> Désarchiver</span>
                </button>
              }
              <button type="button" class="btn btn-ghost btn-sm" (click)="markUnread(t)" title="Marquer comme non lu">
                <app-icon name="mail" [size]="15" />
              </button>
              <button type="button" class="btn btn-ghost btn-sm" (click)="remove(t)" title="Supprimer la conversation">
                <app-icon name="trash-2" [size]="15" />
              </button>
            </div>
          </header>

          <div class="aix-messages" #scroller data-testid="inbox-thread">
            @for (m of t.messages; track m.id; let i = $index) {
              @if (showSubject(t.messages, i)) {
                <p class="aix-subject-sep"><span>{{ m.subject }}</span></p>
              }
              <article class="aix-msg" [class.aix-msg--out]="m.direction === 'OUT'" [class.aix-msg--failed]="!!m.deliveryError">
                <div class="aix-msg__body">{{ m.body }}</div>
                @if (m.attachments.length) {
                  <ul class="aix-attachments">
                    @for (a of m.attachments; track a) {
                      <li title="Pièce jointe reçue : elle n'est pas conservée dans l'admin, demandez-la si besoin.">
                        <app-icon name="paperclip" [size]="12" /> {{ a }}
                      </li>
                    }
                  </ul>
                }
                @if (m.quoted) {
                  <button type="button" class="aix-quoted-toggle" (click)="toggleQuoted(m.id)">
                    <app-icon name="ellipsis" [size]="14" /> {{ isOpen(m.id) ? 'Masquer' : 'Afficher' }} le message cité
                  </button>
                  @if (isOpen(m.id)) { <pre class="aix-quoted">{{ m.quoted }}</pre> }
                }
                <footer class="aix-msg__meta">
                  @if (m.direction === 'OUT') {
                    {{ m.authorName || 'Équipe Darilab' }} ·
                  } @else if (m.otherSender) {
                    depuis {{ m.otherSender }} ·
                  }
                  {{ m.at | date: 'd MMM y, HH:mm' }}
                  @if (m.deliveryError) {
                    <span class="aix-failed">· non envoyé</span>
                    <button type="button" class="btn btn-sm btn-ghost" (click)="retry(m)"><app-icon name="rotate-ccw" [size]="13" /> Réessayer</button>
                  }
                </footer>
              </article>
            }
          </div>

          <form class="aix-reply" (ngSubmit)="sendReply()">
            <label class="sr-only" for="aix-reply">Répondre</label>
            <textarea id="aix-reply" class="form-control" name="reply" rows="4" maxlength="20000"
                      [placeholder]="'Répondre à ' + (t.contact.name || t.contact.email) + '…'"
                      [(ngModel)]="reply" (keydown.control.enter)="sendReply()" (keydown.meta.enter)="sendReply()"></textarea>
            <div class="aix-reply__foot">
              <label class="sr-only" for="aix-reply-tpl">Insérer un modèle</label>
              <select id="aix-reply-tpl" class="form-control aix-tpl-select" [ngModel]="''" name="tpl"
                      (ngModelChange)="insertTemplate($event, t)">
                <option value="">Insérer un modèle…</option>
                @for (tp of templates(); track tp.key) {
                  @if (tp.body) { <option [value]="tp.key">{{ tp.label }}</option> }
                }
              </select>
              <span class="field-hint aix-hide-sm">Ctrl + Entrée</span>
              <button type="submit" class="btn btn-primary" [disabled]="busy() || !reply.trim()">
                <app-icon name="send" [size]="15" /> {{ busy() ? 'Envoi…' : 'Envoyer' }}
              </button>
            </div>
          </form>
        } @else if (threadLoading()) {
          <p class="field-hint aix-pad">Chargement…</p>
        } @else {
          <div class="aix-empty">
            <app-icon name="mail" [size]="36" />
            <h2 class="aix-h2">Aucune conversation ouverte</h2>
            <p class="field-hint">Choisissez une conversation à gauche, ou écrivez à un coach, une demande de club ou un prospect.</p>
            <button type="button" class="btn btn-primary" (click)="newMessage()">
              <app-icon name="mail-plus" [size]="16" /> Nouveau message
            </button>
          </div>
        }
      </section>
    </div>
  `,
  styles: `
    :host { display: block; }
    .aix-head { display: flex; justify-content: space-between; align-items: flex-end; gap: var(--sp-4); flex-wrap: wrap; margin-bottom: var(--sp-4); }
    .aix-status { display: flex; flex-direction: column; gap: 4px; font-size: var(--text-sm); color: var(--ink-2); }
    .aix-status__line { display: inline-flex; align-items: center; gap: 6px; }
    .aix-status__line--ok { color: var(--success, #15803d); }
    .aix-status__line--warn { color: var(--warning-ink, #a16207); }

    .aix { display: grid; grid-template-columns: 340px minmax(0, 1fr); height: calc(100vh - 220px); min-height: 520px;
      padding: 0; overflow: hidden; }
    .aix-list { border-right: 1px solid var(--hairline); display: flex; flex-direction: column; min-height: 0; }
    .aix-list__top { padding: var(--sp-3); display: flex; flex-direction: column; gap: var(--sp-2); border-bottom: 1px solid var(--hairline); }
    .aix-new { justify-content: center; }
    .aix-search { position: relative; display: flex; align-items: center; }
    .aix-search app-icon { position: absolute; left: 10px; color: var(--ink-3); pointer-events: none; }
    .aix-search .form-control { padding-left: 32px; min-height: 0; padding-top: 7px; padding-bottom: 7px; }
    .aix-filters { display: flex; flex-wrap: wrap; gap: 4px; }
    .aix-filter { border: 1px solid var(--hairline); background: none; border-radius: 999px; padding: 3px 10px;
      font-size: var(--text-xs, 12px); color: var(--ink-2); cursor: pointer; }
    .aix-filter--on { background: var(--primary); border-color: var(--primary); color: var(--on-primary); font-weight: 600; }
    .aix-items { list-style: none; margin: 0; padding: 0; overflow-y: auto; flex: 1; }
    .aix-item { display: flex; gap: var(--sp-2); width: 100%; text-align: left; padding: var(--sp-3); background: none; border: 0;
      border-bottom: 1px solid var(--hairline); cursor: pointer; color: var(--ink); align-items: flex-start; }
    .aix-item:hover { background: var(--paper-sunk); }
    .aix-item--on { background: var(--primary-wash); }
    .aix-item__main { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
    .aix-item__row { display: flex; gap: 6px; align-items: baseline; min-width: 0; }
    .aix-item__name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-weight: 500; }
    .aix-item--unread .aix-item__name, .aix-item--unread .aix-item__subject { font-weight: 700; }
    .aix-item__date { font-size: var(--text-xs, 12px); color: var(--ink-3); white-space: nowrap; }
    .aix-item__subject { font-size: var(--text-sm); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .aix-item__preview { font-size: var(--text-sm); color: var(--ink-3); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .aix-you { color: var(--ink-2); }
    .aix-dot { align-self: center; min-width: 20px; height: 20px; border-radius: 999px; background: var(--primary); color: var(--on-primary);
      font-size: 11px; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; padding: 0 6px; }
    .aix-kind { font-size: 10px; font-weight: 700; text-transform: uppercase; letter-spacing: .04em; padding: 1px 6px; border-radius: 4px;
      background: var(--paper-sunk); color: var(--ink-2); white-space: nowrap; }
    .aix-kind[data-kind='COACH'] { background: #e0f2f1; color: #0e6e78; }
    .aix-kind[data-kind='ATHLETE'] { background: #ede9fe; color: #6d28d9; }
    .aix-kind[data-kind='REQUEST'] { background: #fef3c7; color: #92400e; }
    .aix-avatar { flex: none; width: 36px; height: 36px; border-radius: 50%; display: inline-flex; align-items: center; justify-content: center;
      font-size: 13px; font-weight: 700; color: #fff; background: #74767f; }
    .aix-avatar--sm { width: 28px; height: 28px; font-size: 11px; }
    .aix-avatar[data-kind='COACH'] { background: #0e6e78; }
    .aix-avatar[data-kind='ATHLETE'] { background: #7c3aed; }
    .aix-avatar[data-kind='REQUEST'] { background: #d97706; }
    .aix-empty-list { padding: var(--sp-6) var(--sp-4); text-align: center; color: var(--ink-3); }
    .aix-pad { padding: var(--sp-4); }

    .aix-pane { display: flex; flex-direction: column; min-height: 0; min-width: 0; }
    .aix-pane__hd { display: flex; align-items: center; gap: var(--sp-2); padding: var(--sp-3) var(--sp-4); border-bottom: 1px solid var(--hairline); }
    .aix-h2 { margin: 0; font-family: var(--font-display); font-size: var(--text-lg); color: var(--ink); }
    .aix-back { display: none; }
    .aix-thread-hd__who { flex: 1; min-width: 0; display: flex; flex-direction: column; }
    .aix-thread-hd__who .field-hint { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .aix-thread-hd__actions { display: flex; gap: 2px; flex-wrap: wrap; }

    .aix-messages { flex: 1; overflow-y: auto; padding: var(--sp-4); display: flex; flex-direction: column; gap: var(--sp-3);
      background: var(--paper-sunk); }
    .aix-subject-sep { text-align: center; margin: var(--sp-2) 0 0; font-size: var(--text-xs, 12px); color: var(--ink-3); }
    .aix-subject-sep span { background: var(--paper); border: 1px solid var(--hairline); border-radius: 999px; padding: 2px 10px; }
    .aix-msg { max-width: min(640px, 85%); align-self: flex-start; background: var(--paper); border: 1px solid var(--hairline);
      border-radius: 14px 14px 14px 4px; padding: var(--sp-3) var(--sp-3) var(--sp-2); box-shadow: 0 1px 2px rgba(0,0,0,.04); }
    .aix-msg--out { align-self: flex-end; background: var(--primary-wash); border-color: transparent; border-radius: 14px 14px 4px 14px; }
    .aix-msg--failed { border: 1px solid var(--danger); }
    .aix-msg__body { white-space: pre-wrap; overflow-wrap: anywhere; font-size: var(--text-md); color: var(--ink); line-height: 1.5; }
    .aix-msg__meta { margin-top: 6px; font-size: var(--text-xs, 12px); color: var(--ink-3); display: flex; align-items: center; gap: 4px; flex-wrap: wrap; }
    .aix-failed { color: var(--danger); font-weight: 600; }
    .aix-attachments { list-style: none; margin: var(--sp-2) 0 0; padding: 0; display: flex; gap: 4px; flex-wrap: wrap; }
    .aix-attachments li { font-size: var(--text-xs, 12px); background: var(--paper-sunk); border-radius: 6px; padding: 2px 8px; display: inline-flex; gap: 4px; align-items: center; }
    .aix-quoted-toggle { margin-top: 6px; background: none; border: 0; padding: 0; color: var(--ink-3); font-size: var(--text-xs, 12px); cursor: pointer; display: inline-flex; gap: 4px; align-items: center; }
    .aix-quoted { white-space: pre-wrap; font-family: inherit; font-size: var(--text-sm); color: var(--ink-3); border-left: 3px solid var(--hairline); margin: 6px 0 0; padding-left: var(--sp-2); }

    .aix-reply { border-top: 1px solid var(--hairline); padding: var(--sp-3) var(--sp-4); display: flex; flex-direction: column; gap: var(--sp-2); }
    .aix-reply textarea { resize: vertical; min-height: 84px; }
    .aix-reply__foot, .aix-compose__foot { display: flex; align-items: center; gap: var(--sp-2); justify-content: flex-end; flex-wrap: wrap; }
    .aix-compose__foot .field-hint { margin-right: auto; flex: 1 1 260px; }
    .aix-tpl-select { width: auto; min-height: 0; padding: 6px 10px; font-size: var(--text-sm); margin-right: auto; }

    .aix-compose { display: flex; flex-direction: column; gap: var(--sp-3); padding-bottom: var(--sp-4); overflow-y: auto; }
    .aix-compose > :not(.aix-pane__hd) { margin: 0 var(--sp-4); width: auto; }
    .aix-field { display: flex; flex-direction: column; gap: 6px; }
    .aix-field > label { font-size: var(--text-sm); font-weight: 600; color: var(--ink-2); }
    .aix-combo { position: relative; }
    .aix-options { position: absolute; z-index: 5; top: calc(100% + 4px); left: 0; right: 0; list-style: none; margin: 0; padding: 4px;
      background: var(--paper); border: 1px solid var(--hairline); border-radius: var(--radius); box-shadow: 0 8px 24px rgba(0,0,0,.08); max-height: 320px; overflow-y: auto; }
    .aix-options button { display: flex; gap: var(--sp-2); align-items: center; width: 100%; text-align: left; background: none; border: 0;
      padding: 8px; border-radius: 6px; cursor: pointer; color: var(--ink); }
    .aix-options button:hover { background: var(--paper-sunk); }
    .aix-options button > span:last-child { display: flex; flex-direction: column; min-width: 0; }
    .aix-options__none { padding: 8px; }
    .aix-recipient { display: flex; align-items: center; gap: var(--sp-2); border: 1px solid var(--hairline); border-radius: var(--radius); padding: 6px 8px; }
    .aix-recipient__txt { flex: 1; display: flex; flex-direction: column; min-width: 0; }
    .aix-templates { display: flex; gap: 4px; flex-wrap: wrap; align-items: center; }
    .aix-body { resize: vertical; }

    .aix-empty { margin: auto; text-align: center; max-width: 360px; display: flex; flex-direction: column; align-items: center; gap: var(--sp-2); color: var(--ink-3); padding: var(--sp-6); }

    @media (max-width: 900px) {
      .aix { grid-template-columns: minmax(0, 1fr); height: calc(100vh - 170px); }
      .aix-pane { display: none; }
      .aix--thread .aix-list { display: none; }
      .aix--thread .aix-pane { display: flex; }
      .aix-back { display: inline-flex; }
      .aix-hide-sm { display: none; }
      .aix-msg { max-width: 92%; }
      .aix-head .subtitle { display: none; }
      .aix-thread-hd { flex-wrap: wrap; }
      .aix-thread-hd__actions { width: 100%; justify-content: flex-end; }
      .aix-status__line { align-items: flex-start; }
    }
  `,
})
export class AdminInboxComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly toast = inject(ToastService);
  private readonly confirm = inject(ConfirmService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  private readonly scroller = viewChild<ElementRef<HTMLElement>>('scroller');

  readonly filters: { key: InboxFilter; label: string }[] = [
    { key: 'inbox', label: 'Boîte' },
    { key: 'unread', label: 'Non lus' },
    { key: 'accounts', label: 'Comptes' },
    { key: 'requests', label: 'Demandes' },
    { key: 'others', label: 'Autres' },
    { key: 'archived', label: 'Archivés' },
  ];

  readonly status = signal<InboxStatus | null>(null);
  readonly filter = signal<InboxFilter>('inbox');
  readonly query = signal('');
  readonly conversations = signal<InboxSummary[] | null>(null);
  readonly listFailed = signal(false);
  readonly selectedId = signal<string | null>(null);
  readonly thread = signal<InboxDetail | null>(null);
  readonly threadLoading = signal(false);
  readonly composing = signal(false);
  readonly busy = signal(false);
  readonly templates = signal<RelationTemplate[]>([]);
  readonly template = signal<string | null>(null);
  readonly recipient = signal<Recipient | null>(null);
  readonly toQuery = signal('');
  readonly contactOptions = signal<InboxContactOption[]>([]);
  readonly openQuotes = signal<ReadonlySet<string>>(new Set());

  /** Sur téléphone : quel volet est visible. */
  readonly mobilePane = computed(() => (this.composing() || this.selectedId() ? 'thread' : 'list'));

  readonly typedEmail = computed(() => {
    const q = this.toQuery().trim();
    return EMAIL.test(q) ? q.toLowerCase() : null;
  });

  readonly emptyListText = computed(() => {
    if (this.query().trim()) return 'Aucune conversation ne correspond à la recherche.';
    switch (this.filter()) {
      case 'unread': return 'Rien à lire : tout est à jour.';
      case 'archived': return 'Aucune conversation archivée.';
      default: return 'Aucune conversation pour l\'instant. Écrivez un premier message !';
    }
  });

  subject = '';
  body = '';
  reply = '';
  toName = '';

  private readonly search$ = new Subject<string>();
  private readonly contacts$ = new Subject<string>();

  ngOnInit(): void {
    this.admin.inboxStatus().subscribe({ next: (s) => this.status.set(s), error: () => undefined });
    this.admin.emailTemplates().subscribe({ next: (t) => this.templates.set(t), error: () => undefined });

    this.search$.pipe(debounceTime(250), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.loadList());
    this.contacts$
      .pipe(
        debounceTime(200),
        distinctUntilChanged(),
        switchMap((q) => (q.trim().length >= 2 ? this.admin.inboxContacts(q).pipe(catchError(() => of([]))) : of([]))),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((o) => this.contactOptions.set(o));

    this.loadList();
    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((p) => this.fromLink(p.get('c'),
      p.get('user'), p.get('request'), p.get('email'), p.get('name')));
  }

  // --- Liste ----------------------------------------------------------------------------------

  loadList(): void {
    this.admin.inboxConversations(this.filter(), this.query()).subscribe({
      next: (l) => {
        this.conversations.set(l);
        this.listFailed.set(false);
      },
      error: () => this.listFailed.set(true),
    });
  }

  setFilter(f: InboxFilter): void {
    this.filter.set(f);
    this.loadList();
  }

  search(q: string): void {
    this.query.set(q);
    this.search$.next(q);
  }

  select(id: string): void {
    this.router.navigate([], { queryParams: { c: id }, replaceUrl: true });
  }

  back(): void {
    this.composing.set(false);
    this.router.navigate([], { queryParams: {}, replaceUrl: true });
  }

  // --- Fil ------------------------------------------------------------------------------------

  private open(id: string): void {
    this.composing.set(false);
    this.selectedId.set(id);
    if (this.thread()?.id !== id) {
      this.thread.set(null);
      this.reply = '';
    }
    this.threadLoading.set(true);
    this.admin.inboxConversation(id).subscribe({
      next: (t) => {
        this.threadLoading.set(false);
        this.showThread(t);
        // Lu : la pastille de la liste s'éteint sans recharger.
        this.conversations.update((l) => l?.map((c) => (c.id === id ? { ...c, unread: 0 } : c)) ?? l);
      },
      error: () => {
        this.threadLoading.set(false);
        this.selectedId.set(null);
      },
    });
  }

  private showThread(t: InboxDetail): void {
    this.thread.set(t);
    this.selectedId.set(t.id);
    // Le dernier message en vue, comme dans toute messagerie.
    setTimeout(() => {
      const el = this.scroller()?.nativeElement;
      if (el) el.scrollTop = el.scrollHeight;
    });
  }

  sendReply(): void {
    const t = this.thread();
    if (!t || !this.reply.trim() || this.busy()) return;
    this.busy.set(true);
    this.admin.inboxReply(t.id, this.reply).subscribe({
      next: (d) => this.afterSend(d, 'Message envoyé.'),
      error: () => this.busy.set(false),
    });
  }

  retry(m: InboxMessage): void {
    this.admin.inboxRetry(m.id).subscribe({ next: (d) => this.afterSend(d, 'Message renvoyé.') });
  }

  archive(t: InboxDetail, status: 'OPEN' | 'ARCHIVED'): void {
    this.admin.inboxSetStatus(t.id, status).subscribe(() => {
      this.toast.success(status === 'ARCHIVED' ? 'Conversation archivée.' : 'Conversation remise dans la boîte.');
      this.thread.set({ ...t, status });
      this.loadList();
    });
  }

  markUnread(t: InboxDetail): void {
    this.admin.inboxMarkUnread(t.id).subscribe(() => {
      this.toast.info('Marquée comme non lue.');
      this.thread.set(null);
      this.back();
      this.loadList();
    });
  }

  async remove(t: InboxDetail): Promise<void> {
    const ok = await this.confirm.ask({
      title: 'Supprimer la conversation',
      message: `Tous les messages échangés avec ${t.contact.name || t.contact.email} seront définitivement supprimés de l'admin.`,
      confirmLabel: 'Supprimer',
      danger: true,
    });
    if (!ok) return;
    this.admin.inboxDelete(t.id).subscribe(() => {
      this.toast.success('Conversation supprimée.');
      this.thread.set(null);
      this.back();
      this.loadList();
    });
  }

  insertTemplate(key: string, t: InboxDetail): void {
    const tpl = this.templates().find((x) => x.key === key);
    if (!tpl) return;
    const text = fillTemplate(tpl.body, t.contact.name);
    this.reply = this.reply.trim() ? `${this.reply.trimEnd()}\n\n${text}` : text;
  }

  toggleQuoted(id: string): void {
    this.openQuotes.update((s) => {
      const n = new Set(s);
      if (n.has(id)) n.delete(id);
      else n.add(id);
      return n;
    });
  }

  isOpen(id: string): boolean {
    return this.openQuotes().has(id);
  }

  /** Le sujet s'affiche en séparateur au premier message, puis à chaque changement (hors « Re : »). */
  showSubject(list: InboxMessage[], i: number): boolean {
    const s = (list[i].subject ?? '').replace(/^(re|tr|fwd?)\s?:\s*/i, '').trim();
    if (!s) return false;
    if (i === 0) return true;
    const prev = (list[i - 1].subject ?? '').replace(/^(re|tr|fwd?)\s?:\s*/i, '').trim();
    return s !== prev;
  }

  // --- Nouveau message ------------------------------------------------------------------------

  newMessage(prefill?: Recipient): void {
    this.selectedId.set(null);
    this.thread.set(null);
    this.composing.set(true);
    this.recipient.set(prefill ?? null);
    this.toQuery.set('');
    this.contactOptions.set([]);
    this.toName = '';
    const first = this.templates()[0];
    if (first) this.useTemplate(first);
    else {
      this.subject = '';
      this.body = '';
    }
  }

  cancelCompose(): void {
    this.composing.set(false);
    this.back();
  }

  searchContacts(q: string): void {
    this.toQuery.set(q);
    this.contacts$.next(q);
  }

  pick(o: InboxContactOption): void {
    this.recipient.set({ kind: o.kind, id: o.id, name: o.name, email: o.email, label: o.label });
    this.refillTemplate();
  }

  pickEmail(e: string): void {
    this.recipient.set({ kind: 'EMAIL', id: null, name: null, email: e, label: 'Adresse libre' });
    this.refillTemplate();
  }

  pickFirst(): void {
    const o = this.contactOptions()[0];
    if (o) this.pick(o);
    else if (this.typedEmail()) this.pickEmail(this.typedEmail()!);
  }

  clearRecipient(): void {
    this.recipient.set(null);
    this.toQuery.set('');
  }

  useTemplate(t: RelationTemplate): void {
    this.template.set(t.key);
    this.subject = t.subject;
    this.body = fillTemplate(t.body, this.recipient()?.name ?? (this.toName || null));
  }

  /** Le prénom du modèle suit le destinataire choisi, tant que le texte n'a pas été retouché. */
  private refillTemplate(): void {
    const t = this.templates().find((x) => x.key === this.template());
    if (t && t.body && this.body === fillTemplate(t.body, null)) this.useTemplate(t);
  }

  sendNew(): void {
    const r = this.recipient();
    if (!r || !this.subject.trim() || !this.body.trim() || this.busy()) return;
    this.busy.set(true);
    this.admin
      .inboxStart({
        userId: r.kind === 'USER' ? r.id : null,
        clubRequestId: r.kind === 'REQUEST' ? r.id : null,
        email: r.kind === 'EMAIL' ? r.email : null,
        name: r.kind === 'EMAIL' ? this.toName.trim() || null : null,
        subject: this.subject.trim(),
        body: this.body,
      })
      .subscribe({
        next: (d) => {
          this.composing.set(false);
          this.afterSend(d, 'Message envoyé.');
          this.router.navigate([], { queryParams: { c: d.id }, replaceUrl: true });
        },
        error: () => this.busy.set(false),
      });
  }

  private afterSend(d: InboxDetail, message: string): void {
    this.busy.set(false);
    this.reply = '';
    this.showThread(d);
    const failed = d.messages.length && d.messages[d.messages.length - 1].deliveryError;
    if (failed) this.toast.error("Le message n'est pas parti. Il reste dans le fil : réessayez.");
    else this.toast.success(message);
    this.loadList();
  }

  /** Arrivée depuis une fiche ou une alerte : ouvre le fil existant, ou un message déjà adressé. */
  private fromLink(c: string | null, user: string | null, request: string | null, email: string | null, name: string | null): void {
    if (c) {
      if (this.selectedId() !== c || !this.thread()) this.open(c);
      return;
    }
    if (user) {
      this.admin.inboxForUser(user).subscribe((l) => {
        if (l.length) this.select(l[0].id);
        else if (email) this.newMessage({ kind: 'USER', id: user, name, email, label: 'Compte' });
      });
      return;
    }
    if (request) {
      this.admin.inboxForClubRequest(request).subscribe((l) => {
        if (l.length) this.select(l[0].id);
        else if (email) this.newMessage({ kind: 'REQUEST', id: request, name, email, label: 'Demande de club' });
      });
      return;
    }
    if (email && EMAIL.test(email)) {
      this.newMessage({ kind: 'EMAIL', id: null, name, email, label: 'Adresse libre' });
      if (name) this.toName = name;
      return;
    }
    if (!this.composing()) {
      this.selectedId.set(null);
      this.thread.set(null);
    }
  }

  initialsOf(name: string | null, email: string): string {
    return initials(name, email);
  }

  kindLabel(k: InboxContactKind): string {
    return KIND_LABEL[k];
  }

  dateFormat(iso: string): string {
    const d = new Date(iso);
    const now = new Date();
    if (d.toDateString() === now.toDateString()) return 'HH:mm';
    return d.getFullYear() === now.getFullYear() ? 'd MMM' : 'd MMM y';
  }
}
