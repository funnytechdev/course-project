// Контракт CandidateApi: те же поля и формы, что в contracts/public.openapi.json.
// Экраны и store знают только этот интерфейс; настоящий сервер (httpApi) и подмена
// (mockApi) — две его реализации.

export interface User {
  user_id: string;
  email: string;
}

export interface AnalysisResult {
  // 0 — корректная оценка, а не «нет значения».
  score: number;
}

export interface Analysis {
  analysis_id: string;
  vacancy_text: string;
  created_at: string;
  score_source: string;
  result: AnalysisResult;
}

export interface AnalysisList {
  items: Analysis[];
}

export interface LoginInput {
  email: string;
  password: string;
}

export interface CreateAnalysisInput {
  resumeFile: File;
  vacancyText: string;
}

// Необязательные сигналы отправки: по ним экран отличает «отправляем файл»
// от «файл получен, ждём анализ». Контракт синхронный, других стадий нет.
export interface CreateAnalysisProgress {
  onUploadProgress?: (fraction: number) => void;
  onUploaded?: () => void;
}

export interface CandidateApi {
  login(input: LoginInput): Promise<User>;
  me(): Promise<User>;
  logout(): Promise<void>;
  createAnalysis(input: CreateAnalysisInput, progress?: CreateAnalysisProgress): Promise<Analysis>;
  listAnalyses(): Promise<AnalysisList>;
  getAnalysis(analysisId: string): Promise<Analysis>;
}

// Поля запроса, к которым сервер может привязать ошибку (error.field).
export type FieldName = 'email' | 'password' | 'resume_file' | 'vacancy_text';
