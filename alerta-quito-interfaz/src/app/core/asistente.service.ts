import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

export interface RespuestaAsistente {
  respuesta: string;
  tema: string | null;
  sugerencias: string[];
  emergencia: boolean;
}

/** Base del asistente de ayuda (microservicio en Python): nginx lo publica en /chatbot/ (en desarrollo, el proxy). */
export const BASE_ASISTENTE = '/chatbot/api/chatbot';

@Injectable({ providedIn: 'root' })
export class AsistenteService {
  private readonly http = inject(HttpClient);

  inicio(): Observable<RespuestaAsistente> {
    return this.http.get<RespuestaAsistente>(`${BASE_ASISTENTE}/inicio`);
  }

  preguntar(mensaje: string): Observable<RespuestaAsistente> {
    return this.http.post<RespuestaAsistente>(`${BASE_ASISTENTE}/preguntar`, { mensaje });
  }
}
