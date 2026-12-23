import { Button, FormStatus, Spinner, Text } from '@vkontakte/vkui';
import type { ReactNode } from 'react';

// Ошибка и ожидание — всегда разные элементы: role="alert" и role="status".

interface ErrorMessageProps {
  message: string | null;
  onRetry?: () => void;
  retryLabel?: string;
  extra?: ReactNode;
}

export function ErrorMessage({ message, onRetry, retryLabel = 'Повторить', extra }: ErrorMessageProps) {
  if (message === null) return null;
  return (
    <div className="cv-message">
      <FormStatus mode="error" role="alert">
        {message}
      </FormStatus>
      {(onRetry !== undefined || extra !== undefined) && (
        <div className="cv-actions">
          {onRetry !== undefined && (
            <Button type="button" mode="secondary" size="m" onClick={onRetry}>
              {retryLabel}
            </Button>
          )}
          {extra}
        </div>
      )}
    </div>
  );
}

// Пояснение без ошибки (например, «сессия истекла — войдите снова»).
export function Notice({ message }: { message: string | null }) {
  if (message === null) return null;
  return (
    <div className="cv-message">
      <FormStatus role="status">{message}</FormStatus>
    </div>
  );
}

export function Pending({ text, children }: { text: string; children?: ReactNode }) {
  return (
    <div role="status" aria-live="polite" className="cv-pending">
      <div className="cv-pending__line">
        <Spinner size="small" aria-hidden />
        <Text>{text}</Text>
      </div>
      {children}
    </div>
  );
}
