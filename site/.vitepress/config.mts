import footnote from "markdown-it-footnote";
import { defineConfig } from "vitepress";
import llmstxt from "vitepress-plugin-llms";

const repository = "https://github.com/scalar-labs/scalardb-analytics-labs";

// The site's pages are written for the site under site/. The repository's
// Markdown, such as docs/, stays the canonical reference and is linked on
// GitHub rather than published here.
export default defineConfig({
	title: "ScalarDB Analytics Labs",
	description: "Let AI agents answer questions across your data sources, correctly.",
	lang: "en-US",
	base: "/scalardb-analytics-labs/",
	cleanUrls: true,
	lastUpdated: true,
	markdown: {
		config(md) {
			md.use(footnote);
		},
	},
	vite: {
		plugins: [llmstxt({ domain: "https://scalar-labs.github.io" })],
	},
	themeConfig: {
		nav: [
			{ text: "Guide", link: "/guide/getting-started" },
			{ text: "Changelog", link: "/changelog" },
		],
		sidebar: [
			{
				text: "Guide",
				items: [{ text: "Getting started", link: "/guide/getting-started" }],
			},
			{ text: "Changelog", link: "/changelog" },
		],
		outline: [2, 3],
		search: { provider: "local" },
		editLink: { pattern: `${repository}/edit/main/site/:path` },
		socialLinks: [{ icon: "github", link: repository }],
	},
});
