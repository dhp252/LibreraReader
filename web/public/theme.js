// Runs before the first picture, so a dark screen does not flash white. App.tsx takes over from here.
(() => {
	let theme
	try {
		theme = JSON.parse(localStorage.getItem("ygg.settings")).theme
	} catch { /* nothing kept yet */ }
	if (theme !== "light" && theme !== "dark")
		theme = matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light"
	document.documentElement.dataset.theme = theme
	document.querySelector("meta[name=color-scheme]").content = theme
})()
