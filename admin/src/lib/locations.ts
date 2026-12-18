export type DistrictNode = { code: string; name: string };
export type CityNode = { code: string; name: string; districts: DistrictNode[] };
export type ProvinceNode = { code: string; name: string; cities: CityNode[] };
export type CountryNode = { code: string; name: string; provinces: ProvinceNode[] };
export type LocationCatalog = { countries: CountryNode[] };

export type LocationValue = { country?: string | null; province?: string | null; city?: string | null; district?: string | null };

export const CHINA = "China";

export function chinaOf(catalog: LocationCatalog | null): CountryNode | null {
  if (!catalog) return null;
  return catalog.countries.find((c) => c.code === CHINA) ?? catalog.countries[0] ?? null;
}

export function provincesOf(catalog: LocationCatalog | null, country?: string | null): ProvinceNode[] {
  return chinaOf(catalog)?.provinces ?? (country ? catalog?.countries.find((c) => c.code === country)?.provinces ?? [] : []);
}

export function citiesOf(catalog: LocationCatalog | null, country?: string | null, province?: string | null): CityNode[] {
  if (!province) return [];
  return provincesOf(catalog, country || CHINA).find((p) => p.code === province)?.cities ?? [];
}

export function districtsOf(catalog: LocationCatalog | null, country?: string | null, province?: string | null, city?: string | null): DistrictNode[] {
  if (!city) return [];
  return citiesOf(catalog, country || CHINA, province).find((c) => c.code === city)?.districts ?? [];
}

export function locationLabel(v: LocationValue): string {
  return [v.province, v.city, v.district].filter(Boolean).join(" / ");
}
