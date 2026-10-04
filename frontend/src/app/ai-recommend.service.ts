import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';

/** เมนูในคำตอบ — แสดงเป็น text ธรรมดาเท่านั้น */
export interface AiRecipe {
  id: string;
  displayName: string;
  menuName: string;
  imageUrl: string | null;
  /** ยังไม่มีข้อมูล → null (ซ่อน) */
  calories: string | null;
  tags: string[];
  liked: boolean;
}

export interface AiChatResponse {
  reply: string;
  notices: string[];
  recipes: AiRecipe[];
  requestedCount: number;
  unsupported: string[];
  conditionsToken: string;
  source: 'llm' | 'fallback';
  offTopic: boolean;
  remaining: number;
  limit: number;
}

export interface AiChatConfig { chips: string[]; maxLength: number; maxCount: number; remaining: number; limit: number; }

export interface AiChatTurn { role: 'user' | 'assistant'; text: string; }

/** /api/recommend/ai/* — login หรือ guest (cookie kr_anon) */
@Injectable({ providedIn: 'root' })
export class AiRecommendService {

  constructor(private http: HttpClient) {}

  config() {
    return this.http.get<AiChatConfig>('/api/recommend/ai/config', { withCredentials: true });
  }

  ask(message: string, history: AiChatTurn[]) {
    return this.http.post<AiChatResponse>('/api/recommend/ai/chat', { message, history, mode: 'new' }, { withCredentials: true });
  }

  /** "ขอเมนูอื่น" — เงื่อนไขเดิมจาก token ที่ server sign (ไม่นับโควตา) */
  more(conditionsToken: string, history: AiChatTurn[]) {
    return this.http.post<AiChatResponse>('/api/recommend/ai/chat', { mode: 'more', conditionsToken, history }, { withCredentials: true });
  }

  like(recipeId: string) {
    return this.http.post<void>(`/api/recipes/${encodeURIComponent(recipeId)}/like`, { source: 'AI' });
  }
}
