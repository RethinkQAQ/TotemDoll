export function pngPath(value: unknown): value is string;
export function vanillaPath(value: unknown): value is string;

export interface ConvertOptions<T> {
  id?: string;
  name?: string;
  baseTexture?: string;
  skin?: boolean;
  textureOverrides?: Record<string, string>;
  inputs?: ReadonlyMap<string, T>;
}

export function convertModel<T = Blob>(project: unknown, options?: ConvertOptions<T>): {
  style: import("../templates/template-registry").StyleDefinition;
  geometry: object;
  animations: object | null;
  pngs: Map<string, T | string>;
  warnings: string[];
};
