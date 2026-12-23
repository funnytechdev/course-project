import { makeAutoObservable, runInAction } from 'mobx';
import { DEFAULT_LIMITS, type UploadLimits } from '../config';
import type { Analysis, CandidateApi, CreateAnalysisInput, User } from '../types/candidate';
import { describeFailure, SESSION_EXPIRED_MESSAGE, type Failure, type FailureKind, type Operation } from './failures';
import { checkResumeFile, checkResumeMeta, countChars, isBlank, vacancyError } from './formRules';

export type Screen = 'starting' | 'login' | 'list' | 'create' | 'detail';
export type AsyncState = 'idle' | 'loading' | 'success' | 'error';
export type CreatePhase = 'idle' | 'sending' | 'analyzing';
export type Place = { screen: 'list' } | { screen: 'create' } | { screen: 'detail'; analysisId: string };

type LoginField = 'email' | 'password';
type CreateField = 'resume_file' | 'vacancy_text';

export interface StorageLike {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

export interface CandidateStoreOptions {
  // По умолчанию — sessionStorage вкладки (в браузере) или память (в тестах).
  storage?: StorageLike;
  now?: () => number;
  limits?: UploadLimits;
}

// Черновик вакансии и последнее место хранятся в sessionStorage вкладки вместе с id
// владельца: после повторного входа того же пользователя они возвращаются, другому —
// нет. Пароль, пропуск и файл резюме туда не попадают.
export const DRAFT_KEY = 'cvmatch.vacancyDraft';
export const PLACE_KEY = 'cvmatch.place';

const FILE_READ_FAILED =
  'Не удалось прочитать файл: возможно, его переместили или он открыт в другой программе. Выберите файл снова.';

// Текст отказа для человека; для чужих (не ApiError) ошибок — их собственное сообщение.
export function messageOf(error: unknown, operation: Operation = 'start', limits: UploadLimits = DEFAULT_LIMITS): string {
  return describeFailure(error, operation, limits).message;
}

export function memoryStorage(): StorageLike {
  const values = new Map<string, string>();
  return {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => void values.set(key, value),
    removeItem: (key) => void values.delete(key),
  };
}

function defaultStorage(): StorageLike {
  try {
    const storage = (globalThis as { sessionStorage?: StorageLike }).sessionStorage;
    if (storage !== undefined) return storage;
  } catch {
    // Хранилище может быть запрещено настройками браузера — тогда только память.
  }
  return memoryStorage();
}

function isPlace(value: unknown): value is Place {
  if (value === null || typeof value !== 'object') return false;
  const place = value as { screen?: unknown; analysisId?: unknown };
  if (place.screen === 'list' || place.screen === 'create') return true;
  return place.screen === 'detail' && typeof place.analysisId === 'string' && /^[1-9][0-9]*$/.test(place.analysisId);
}

export class CandidateStore {
  screen: Screen = 'starting';
  user: User | null = null;
  // E-mail последнего входа: подставляется в форму после истечения сессии.
  lastEmail = '';

  // Старт: GET /me до показа любого защищённого экрана.
  startState: AsyncState = 'idle';
  startError: string | null = null;

  // Вход и выход. Отказ выхода тоже пишется в authError (экран и пользователь остаются).
  authState: AsyncState = 'idle';
  logoutState: AsyncState = 'idle';
  authError: string | null = null;
  authNotice: string | null = null;
  loginFieldErrors: Partial<Record<LoginField, string>> = {};
  loginRetryAt: number | null = null;
  loginFailureKind: FailureKind | null = null;

  // История.
  items: Analysis[] = [];
  historyState: AsyncState = 'idle';
  historyError: string | null = null;

  // Результат.
  detail: Analysis | null = null;
  selectedId: string | null = null;
  detailState: AsyncState = 'idle';
  detailError: string | null = null;
  detailFailureKind: FailureKind | null = null;

  // Форма нового анализа (управляемые поля живут здесь, чтобы пережить повторный вход).
  resumeFile: File | null = null;
  resumeCheck: AsyncState = 'idle';
  resumeError: string | null = null;
  vacancyText = '';
  vacancyTouched = false;
  draftRestored = false;
  createState: AsyncState = 'idle';
  createError: string | null = null;
  createFieldErrors: Partial<Record<CreateField, string>> = {};
  createPhase: CreatePhase = 'idle';
  uploadProgress = 0;
  analyzingSince: number | null = null;

  // Номера поколений против поздних ответов: ответ применяется, только если за время
  // ожидания не сменился сеанс (вход/выход/истечение) и, для результата, выбор записи.
  private sessionVersion = 0;
  private selectionVersion = 0;
  private historyVersion = 0;
  private fileVersion = 0;
  // Чей сейчас черновик в памяти (id пользователя).
  private draftOwner: string | null = null;

  private readonly api: CandidateApi;
  private readonly storage: StorageLike;
  private readonly now: () => number;
  readonly limits: UploadLimits;

  constructor(api: CandidateApi, options: CandidateStoreOptions = {}) {
    this.api = api;
    this.storage = options.storage ?? defaultStorage();
    this.now = options.now ?? (() => Date.now());
    this.limits = options.limits ?? DEFAULT_LIMITS;
    makeAutoObservable<CandidateStore, 'api' | 'storage' | 'now'>(
      this,
      { api: false, storage: false, now: false, limits: false },
      { autoBind: true },
    );
  }

  // ---------- Производные значения ----------

  get place(): Place | null {
    switch (this.screen) {
      case 'list':
        return { screen: 'list' };
      case 'create':
        return { screen: 'create' };
      case 'detail':
        return this.selectedId === null ? { screen: 'list' } : { screen: 'detail', analysisId: this.selectedId };
      default:
        return null;
    }
  }

  get vacancyLength(): number {
    return countChars(this.vacancyText);
  }

  get vacancyMessage(): string | null {
    return this.createFieldErrors.vacancy_text ?? vacancyError(this.vacancyText, this.vacancyTouched, this.limits);
  }

  get resumeMessage(): string | null {
    return this.createFieldErrors.resume_file ?? this.resumeError;
  }

  get canSubmit(): boolean {
    return (
      this.createState !== 'loading' &&
      this.resumeFile !== null &&
      this.resumeCheck === 'success' &&
      this.resumeMessage === null &&
      !isBlank(this.vacancyText) &&
      vacancyError(this.vacancyText, true, this.limits) === null &&
      this.createFieldErrors.vacancy_text === undefined
    );
  }

  // Почему кнопка «Сравнить» недоступна — словами, рядом с кнопкой.
  get submitHint(): string | null {
    if (this.createState === 'loading' || this.canSubmit) return null;
    const noFile = this.resumeFile === null;
    const noVacancy = isBlank(this.vacancyText);
    if (noFile && noVacancy) return 'Чтобы отправить, выберите файл резюме и вставьте текст вакансии.';
    if (noFile) return 'Осталось выбрать файл резюме.';
    if (this.resumeCheck === 'loading') return 'Подождите: проверяем файл.';
    if (noVacancy) return 'Осталось вставить текст вакансии.';
    return 'Исправьте отмеченные поля, чтобы отправить.';
  }

  // Файл после перезагрузки браузер не вернёт — экран прямо просит выбрать его снова.
  get needsFileAgain(): boolean {
    return this.draftRestored && this.resumeFile === null && this.vacancyText !== '';
  }

  loginWaitSeconds(at: number = this.now()): number {
    if (this.loginRetryAt === null) return 0;
    return Math.max(0, Math.ceil((this.loginRetryAt - at) / 1000));
  }

  // ---------- Старт, вход, выход ----------

  async start(): Promise<void> {
    if (this.startState === 'loading') return;
    const version = this.sessionVersion;
    this.screen = 'starting';
    this.startState = 'loading';
    this.startError = null;
    try {
      const user = await this.api.me();
      if (version !== this.sessionVersion) return;
      runInAction(() => {
        this.startState = 'success';
        this.beginSession(user);
      });
    } catch (error) {
      if (version !== this.sessionVersion) return;
      runInAction(() => {
        const failure = describeFailure(error, 'start', this.limits);
        if (failure.kind === 'session-expired' || failure.kind === 'unauthenticated') {
          this.startState = 'success';
          this.screen = 'login';
          // Первое открытие без сеанса — без сообщения. Если сервер сказал «истёк» или
          // в этой вкладке была работа без выхода по кнопке (запомнено место), значит,
          // сеанс закончился сам: браузер выбрасывает cookie по Max-Age = сроку сеанса,
          // и сервер видит уже «нет пропуска», а не «истёк».
          const hadSession = failure.kind === 'session-expired' || this.hasStoredPlace();
          this.authNotice = hadSession ? SESSION_EXPIRED_MESSAGE : null;
        } else {
          this.startState = 'error';
          this.startError = failure.message;
        }
      });
    }
  }

  async login(email: string, password: string): Promise<boolean> {
    if (this.authState === 'loading' || this.loginWaitSeconds() > 0) return false;
    const version = this.sessionVersion;
    this.authState = 'loading';
    this.authError = null;
    this.loginFieldErrors = {};
    this.lastEmail = email.trim();
    this.loginFailureKind = null;
    try {
      const user = await this.api.login({ email: email.trim(), password });
      if (version !== this.sessionVersion) return false;
      runInAction(() => {
        this.authState = 'success';
        this.loginRetryAt = null;
        this.beginSession(user);
      });
      return true;
    } catch (error) {
      if (version !== this.sessionVersion) return false;
      runInAction(() => {
        const failure = describeFailure(error, 'login', this.limits);
        this.authState = 'error';
        this.loginFailureKind = failure.kind;
        if (failure.kind === 'field' && (failure.field === 'email' || failure.field === 'password')) {
          this.loginFieldErrors = { [failure.field]: failure.message };
        } else {
          this.authError = failure.message;
        }
        if (failure.kind === 'rate-limited' && failure.retryAfterSeconds !== null) {
          this.loginRetryAt = this.now() + failure.retryAfterSeconds * 1000;
        }
      });
      return false;
    }
  }

  async logout(): Promise<void> {
    if (this.logoutState === 'loading') return;
    const version = this.sessionVersion;
    this.logoutState = 'loading';
    this.authError = null;
    try {
      await this.api.logout();
    } catch (error) {
      if (version !== this.sessionVersion) return;
      const failure = describeFailure(error, 'logout', this.limits);
      // 401 при выходе значит, что сеанса уже нет, — выходим и на клиенте.
      if (failure.kind !== 'session-expired' && failure.kind !== 'unauthenticated') {
        runInAction(() => {
          this.logoutState = 'error';
          this.authError = failure.message;
        });
        return;
      }
    }
    if (version !== this.sessionVersion) return;
    runInAction(() => this.clearSession());
  }

  clearLoginFieldError(field: LoginField): void {
    delete this.loginFieldErrors[field];
  }

  // ---------- Навигация ----------

  openList(): void {
    this.go({ screen: 'list' });
  }

  openCreate(): void {
    this.go({ screen: 'create' });
  }

  compareAgain(): void {
    if (this.detail === null || this.detailState !== 'success') return;
    this.resetForm();
    this.setVacancy(this.detail.vacancy_text);
    this.draftRestored = true;
    this.openCreate();
  }

  // ---------- История и результат ----------

  async loadHistory(): Promise<void> {
    const version = this.sessionVersion;
    const own = ++this.historyVersion;
    this.historyState = 'loading';
    this.historyError = null;
    try {
      const list = await this.api.listAnalyses();
      if (version !== this.sessionVersion || own !== this.historyVersion) return;
      runInAction(() => {
        this.items = list.items;
        this.historyState = 'success';
      });
    } catch (error) {
      if (version !== this.sessionVersion || own !== this.historyVersion) return;
      runInAction(() => {
        const failure = this.fail(error, 'list');
        if (failure === null) return;
        this.historyState = 'error';
        this.historyError = failure.message;
      });
    }
  }

  async selectAnalysis(analysisId: string): Promise<void> {
    const version = this.sessionVersion;
    const own = ++this.selectionVersion;
    this.screen = 'detail';
    this.selectedId = analysisId;
    this.detail = null;
    this.detailState = 'loading';
    this.detailError = null;
    this.detailFailureKind = null;
    this.savePlace();
    try {
      const analysis = await this.api.getAnalysis(analysisId);
      if (version !== this.sessionVersion || own !== this.selectionVersion) return;
      runInAction(() => {
        this.detail = analysis;
        this.detailState = 'success';
      });
    } catch (error) {
      // Устаревший отказ так же не должен перезаписать актуальный результат.
      if (version !== this.sessionVersion || own !== this.selectionVersion) return;
      runInAction(() => {
        const failure = this.fail(error, 'detail');
        if (failure === null) return;
        this.detailState = 'error';
        this.detailError = failure.message;
        this.detailFailureKind = failure.kind;
      });
    }
  }

  // ---------- Форма и отправка ----------

  async chooseFile(file: File | null): Promise<void> {
    const own = ++this.fileVersion;
    this.resumeFile = file;
    this.resumeError = null;
    delete this.createFieldErrors.resume_file;
    this.draftRestored = false;
    this.draftOwner = this.user?.user_id ?? this.draftOwner;
    if (file === null) {
      this.resumeCheck = 'idle';
      return;
    }
    const meta = checkResumeMeta(file, this.limits);
    if (meta !== null) {
      this.resumeCheck = 'error';
      this.resumeError = meta;
      return;
    }
    this.resumeCheck = 'loading';
    try {
      const message = await checkResumeFile(file, this.limits);
      if (own !== this.fileVersion) return;
      runInAction(() => {
        this.resumeCheck = message === null ? 'success' : 'error';
        this.resumeError = message;
      });
    } catch {
      if (own !== this.fileVersion) return;
      runInAction(() => {
        this.resumeCheck = 'error';
        this.resumeError = FILE_READ_FAILED;
      });
    }
  }

  setVacancy(text: string): void {
    this.vacancyText = text;
    delete this.createFieldErrors.vacancy_text;
    this.draftOwner = this.user?.user_id ?? this.draftOwner;
    this.saveDraft();
  }

  touchVacancy(): void {
    this.vacancyTouched = true;
  }

  async submitAnalysis(): Promise<boolean> {
    this.vacancyTouched = true;
    if (!this.canSubmit || this.resumeFile === null) return false;
    return this.createAnalysis({ resumeFile: this.resumeFile, vacancyText: this.vacancyText });
  }

  // Повторный вызов во время ожидания не доходит до API.
  async createAnalysis(input: CreateAnalysisInput): Promise<boolean> {
    if (this.createState === 'loading') return false;
    const version = this.sessionVersion;
    this.createState = 'loading';
    this.createError = null;
    this.createFieldErrors = {};
    this.createPhase = 'sending';
    this.uploadProgress = 0;
    this.analyzingSince = null;
    const current = () => version === this.sessionVersion && this.createState === 'loading';
    try {
      const analysis = await this.api.createAnalysis(input, {
        onUploadProgress: (fraction) =>
          runInAction(() => {
            if (current()) this.uploadProgress = Math.min(1, Math.max(0, fraction));
          }),
        onUploaded: () =>
          runInAction(() => {
            if (!current() || this.createPhase === 'analyzing') return;
            this.createPhase = 'analyzing';
            this.uploadProgress = 1;
            this.analyzingSince = this.now();
          }),
      });
      if (version !== this.sessionVersion) return false;
      runInAction(() => {
        if (this.historyState === 'success') {
          this.items = [analysis, ...this.items.filter((item) => item.analysis_id !== analysis.analysis_id)];
        }
        this.resetForm();
        this.createState = 'success';
        this.selectionVersion += 1;
        this.selectedId = analysis.analysis_id;
        this.detail = analysis;
        this.detailState = 'success';
        this.detailError = null;
        this.screen = 'detail';
        this.savePlace();
      });
      return true;
    } catch (error) {
      if (version !== this.sessionVersion) return false;
      runInAction(() => {
        this.createPhase = 'idle';
        this.analyzingSince = null;
        const failure = this.fail(error, 'create');
        if (failure === null) return;
        this.createState = 'error';
        if (failure.kind === 'field' && (failure.field === 'resume_file' || failure.field === 'vacancy_text')) {
          this.createFieldErrors = { [failure.field]: failure.message };
        } else {
          this.createError = failure.requestId ? `${failure.message} Номер обращения — ${failure.requestId}` : failure.message;
        }
      });
      return false;
    }
  }

  // ---------- Внутреннее ----------

  // Единая точка для отказов защищённых запросов: 401 завершает сеанс и уводит на вход,
  // запомнив место; остальное возвращается операции, чтобы показать на её экране.
  private fail(error: unknown, operation: Operation): Failure | null {
    const failure = describeFailure(error, operation, this.limits);
    if (failure.kind === 'session-expired' || failure.kind === 'unauthenticated') {
      // 401 «нет пропуска» посреди работы — тоже истёкший сеанс: браузер сам выбросил
      // cookie, когда кончился её Max-Age (он равен сроку сеанса на сервере).
      this.endSession(this.user !== null ? { ...failure, message: SESSION_EXPIRED_MESSAGE } : failure);
      return null;
    }
    return failure;
  }

  private hasStoredPlace(): boolean {
    try {
      return this.storage.getItem(PLACE_KEY) !== null;
    } catch {
      return false;
    }
  }

  private go(place: Place): void {
    if (this.user === null) return;
    if (place.screen === 'detail') {
      void this.selectAnalysis(place.analysisId);
      return;
    }
    this.selectionVersion += 1;
    this.screen = place.screen;
    if (place.screen === 'create' && this.createState === 'success') this.createState = 'idle';
    this.savePlace();
    if (place.screen === 'list') void this.loadHistory();
  }

  private beginSession(user: User): void {
    this.sessionVersion += 1;
    if (this.draftOwner !== null && this.draftOwner !== user.user_id) this.resetForm();
    this.user = user;
    this.lastEmail = user.email;
    this.draftOwner = user.user_id;
    this.authNotice = null;
    this.authError = null;
    this.loginFieldErrors = {};
    this.logoutState = 'idle';
    const draft = this.readOwned(DRAFT_KEY, user);
    if (typeof draft === 'string' && draft !== '' && this.vacancyText === '') {
      this.vacancyText = draft;
      this.draftRestored = this.resumeFile === null;
    }
    const place = this.readOwned(PLACE_KEY, user);
    this.go(isPlace(place) ? place : { screen: 'list' });
  }

  // Сеанс закончился не по желанию пользователя: место и черновик уже сохранены,
  // форма в памяти остаётся (тот же пользователь получит её обратно, другой — нет).
  private endSession(failure: Failure): void {
    this.sessionVersion += 1;
    this.selectionVersion += 1;
    this.user = null;
    this.resetRequests();
    this.authState = 'idle';
    this.authError = null;
    this.authNotice = failure.message;
    this.screen = 'login';
  }

  // Выход по кнопке: всё, что связано с пользователем, стирается и из вкладки.
  private clearSession(): void {
    this.sessionVersion += 1;
    this.selectionVersion += 1;
    this.user = null;
    this.resetRequests();
    this.resetForm();
    this.draftOwner = null;
    this.remove(DRAFT_KEY);
    this.remove(PLACE_KEY);
    this.authState = 'idle';
    this.authNotice = null;
    this.screen = 'login';
  }

  private resetRequests(): void {
    this.items = [];
    this.historyState = 'idle';
    this.historyError = null;
    this.detail = null;
    this.selectedId = null;
    this.detailState = 'idle';
    this.detailError = null;
    this.createState = 'idle';
    this.createError = null;
    this.createPhase = 'idle';
    this.uploadProgress = 0;
    this.analyzingSince = null;
    this.logoutState = 'idle';
  }

  private resetForm(): void {
    this.fileVersion += 1;
    this.resumeFile = null;
    this.resumeCheck = 'idle';
    this.resumeError = null;
    this.vacancyText = '';
    this.vacancyTouched = false;
    this.draftRestored = false;
    this.createFieldErrors = {};
    this.createError = null;
    this.remove(DRAFT_KEY);
  }

  private saveDraft(): void {
    if (this.user === null) return;
    if (this.vacancyText === '') this.remove(DRAFT_KEY);
    else this.write(DRAFT_KEY, { owner: this.user.user_id, value: this.vacancyText });
  }

  private savePlace(): void {
    const place = this.place;
    if (this.user !== null && place !== null) this.write(PLACE_KEY, { owner: this.user.user_id, value: place });
  }

  private readOwned(key: string, user: User): unknown {
    try {
      const raw = this.storage.getItem(key);
      if (raw === null) return null;
      const parsed = JSON.parse(raw) as { owner?: unknown; value?: unknown };
      return parsed.owner === user.user_id ? parsed.value : null;
    } catch {
      return null;
    }
  }

  private write(key: string, value: unknown): void {
    try {
      this.storage.setItem(key, JSON.stringify(value));
    } catch {
      // Нет места или хранилище запрещено: черновик просто не переживёт перезагрузку.
    }
  }

  private remove(key: string): void {
    try {
      this.storage.removeItem(key);
    } catch {
      // см. write
    }
  }
}
