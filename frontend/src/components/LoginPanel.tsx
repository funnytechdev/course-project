import { Button, FormItem, Group, Input, Panel, PanelHeader, Spinner, Text } from '@vkontakte/vkui';
import { observer } from 'mobx-react-lite';
import { useState, type FormEvent } from 'react';
import type { CandidateStore } from '../state/candidateStore';
import { waitText } from '../state/failures';
import { emailError, passwordError } from '../state/formRules';
import { ErrorMessage, Notice, Pending } from './ErrorMessage';
import { useNow } from './useNow';

interface LoginPanelProps {
  id: string;
  store: CandidateStore;
  hint?: string;
}

export const LoginPanel = observer(function LoginPanel({ id, store, hint }: LoginPanelProps) {
  const [email, setEmail] = useState(store.lastEmail);
  const [password, setPassword] = useState('');
  const [emailTouched, setEmailTouched] = useState(false);
  const now = useNow(store.loginRetryAt !== null);
  const wait = store.loginWaitSeconds(now);
  const loading = store.authState === 'loading';

  const emailMessage = store.loginFieldErrors.email ?? (emailTouched ? emailError(email) : null);
  const passwordMessage = store.loginFieldErrors.password ?? passwordError(password);
  const emailMissing = email.trim() === '';
  const passwordMissing = password === '';
  const canSubmit =
    !loading && wait === 0 && !emailMissing && !passwordMissing && emailError(email) === null && passwordError(password) === null;

  let submitHint: string | null = null;
  if (!loading && wait === 0) {
    if (emailMissing && passwordMissing) submitHint = 'Введите e-mail и пароль, чтобы войти.';
    else if (emailMissing) submitHint = 'Осталось ввести e-mail.';
    else if (passwordMissing) submitHint = 'Осталось ввести пароль.';
    else if (!canSubmit) submitHint = 'Исправьте отмеченное поле, чтобы войти.';
  }

  // 429: текст с отсчётом строится здесь, пока идёт ожидание; потом кнопка оживает сама.
  let error = store.authError;
  if (store.loginFailureKind === 'rate-limited' && store.loginRetryAt !== null) {
    error =
      wait > 0
        ? `Слишком много неудачных попыток, поэтому вход временно закрыт для защиты аккаунта. Попробуйте через ${waitText(wait)}.`
        : null;
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    setEmailTouched(true);
    if (!canSubmit) return;
    const ok = await store.login(email, password);
    if (!ok && store.loginFailureKind === 'invalid-login') setPassword('');
  }

  return (
    <Panel id={id}>
      <PanelHeader>
        <span className="cv-panel-title">Вход</span>
      </PanelHeader>
      <Group>
        <form onSubmit={submit} noValidate>
          <Notice message={store.authNotice} />
          <FormItem
            top="E-mail"
            htmlFor="login-email"
            status={emailMessage !== null ? 'error' : 'default'}
            bottom={emailMessage}
            bottomId="login-email-message"
          >
            <Input
              id="login-email"
              data-testid="email"
              type="email"
              autoComplete="username"
              inputMode="email"
              value={email}
              disabled={loading}
              aria-invalid={emailMessage !== null}
              aria-describedby={emailMessage !== null ? 'login-email-message' : undefined}
              onChange={(event) => {
                setEmail(event.target.value);
                store.clearLoginFieldError('email');
              }}
              onBlur={() => setEmailTouched(true)}
            />
          </FormItem>
          <FormItem
            top="Пароль"
            htmlFor="login-password"
            status={passwordMessage !== null ? 'error' : 'default'}
            bottom={passwordMessage}
            bottomId="login-password-message"
          >
            <Input
              id="login-password"
              data-testid="password"
              type="password"
              autoComplete="current-password"
              value={password}
              disabled={loading}
              aria-invalid={passwordMessage !== null}
              aria-describedby={passwordMessage !== null ? 'login-password-message' : undefined}
              onChange={(event) => {
                setPassword(event.target.value);
                store.clearLoginFieldError('password');
              }}
            />
          </FormItem>
          <ErrorMessage message={error} />
          <FormItem>
            <Button
              type="submit"
              size="l"
              stretched
              data-testid="login"
              disabled={!canSubmit}
              before={loading ? <Spinner size="small" noColor aria-hidden /> : undefined}
            >
              {loading ? 'Входим…' : 'Войти'}
            </Button>
            {submitHint !== null && (
              <Text className="cv-hint" id="login-hint">
                {submitHint}
              </Text>
            )}
          </FormItem>
          {loading && <Pending text="Проверяем e-mail и пароль…" />}
          {hint !== undefined && <Text className="cv-hint cv-hint--padded">{hint}</Text>}
        </form>
      </Group>
    </Panel>
  );
});
