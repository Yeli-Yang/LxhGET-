export interface ProjectConfig {
  schema_version: number;
  project_id: string;
  display_name: string;
  short_name: string;
  tagline: string;
  site_url: string;
  github_repo_url: string;
  android_application_id: string;
  cadence: 'solar_terms' | 'none';
  retention_months: number;
  max_issues: number;
  archive_all_years?: boolean;
  year_grouping?: 'solar_term_year' | 'calendar_year';
  source_default_credit: string;
  copyright_notice: string;
  signing_cert_sha256: string;
  ios_shortcut_url: string;
  notice: string | null;
}

declare const __PROJECT_CONFIG__: ProjectConfig;

export function getProjectConfig(): ProjectConfig {
  return __PROJECT_CONFIG__;
}
