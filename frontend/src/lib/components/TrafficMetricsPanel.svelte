<script lang="ts">
	export interface TrafficMetrics {
		today: {
			date: string;
			pageVisits: number;
			totalRequests: number;
			uniqueVisitors: number;
			success2xx: number;
			error4xx: number;
			error5xx: number;
			avgLatencyMs: number;
		};
		allTime: {
			pageVisits: number;
			totalRequests: number;
			success2xx: number;
			error4xx: number;
			error5xx: number;
			successRatePercent: number;
		};
		realtime: {
			requestsPerMinute: number;
			requestsLastHour: number;
			visitsLastHour: number;
			activeVisitorsLast15m: number;
			avgLatencyMs: number;
			p95LatencyMs: number;
			maxLatencyMs: number;
		};
		shareStats: {
			activeLinks: number;
			totalShareDownloads: number;
			totalShareUploads: number;
		};
		minuteTimeline: { time: string; requests: number; visits: number }[];
		dailyHistory: { date: string; pageVisits: number; totalRequests: number; uniqueVisitors: number }[];
		topEndpoints: { endpoint: string; count: number; avgLatencyMs: number }[];
		topPages: { path: string; visits: number }[];
		recentRequests: {
			method: string;
			path: string;
			status: number;
			latencyMs: number;
			clientIp: string;
			timestamp: number;
		}[];
	}

	interface Props {
		trafficMetrics: TrafficMetrics | null;
	}

	let { trafficMetrics }: Props = $props();

	let chartMode = $state<'30m' | '14d'>('30m');
	let hoveredPoint = $state<{ label: string; requests: number; visits: number } | null>(null);

	let chartPoints = $derived.by(() => {
		if (!trafficMetrics) return [];
		if (chartMode === '30m') {
			return (trafficMetrics.minuteTimeline || []).map((p) => ({
				label: p.time,
				requests: p.requests,
				visits: p.visits
			}));
		}
		return (trafficMetrics.dailyHistory || []).map((d) => ({
			label: d.date.slice(5),
			requests: d.totalRequests,
			visits: d.pageVisits
		}));
	});

	let maxChartVal = $derived.by(() => {
		if (!chartPoints.length) return 1;
		return Math.max(1, ...chartPoints.map((p) => Math.max(p.requests, p.visits)));
	});

	function formatNum(n: number | undefined): string {
		if (n === undefined || n === null) return '0';
		return new Intl.NumberFormat('vi-VN').format(n);
	}

	function formatTime(ts: number): string {
		return new Date(ts).toLocaleTimeString('vi-VN', {
			hour: '2-digit',
			minute: '2-digit',
			second: '2-digit'
		});
	}

	function methodBadgeClass(method: string): string {
		switch (method?.toUpperCase()) {
			case 'GET':
				return 'bg-sky-500/15 text-sky-300 border-sky-500/30';
			case 'POST':
				return 'bg-emerald-500/15 text-emerald-300 border-emerald-500/30';
			case 'PUT':
				return 'bg-amber-500/15 text-amber-300 border-amber-500/30';
			case 'DELETE':
				return 'bg-rose-500/15 text-rose-300 border-rose-500/30';
			default:
				return 'bg-zinc-800 text-zinc-300 border-zinc-700';
		}
	}

	function statusBadgeClass(status: number): string {
		if (status >= 200 && status < 300) return 'text-emerald-400';
		if (status >= 300 && status < 400) return 'text-sky-400';
		if (status >= 400 && status < 500) return 'text-amber-400';
		return 'text-rose-400';
	}
</script>

<div class="space-y-6">
	<!-- SECTION HEADER -->
	<div class="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
		<div>
			<h2 class="text-base font-bold text-zinc-100 flex items-center gap-2">
				<span class="w-2.5 h-2.5 rounded-full bg-sky-400 animate-pulse"></span>
				Thống Kê Truy Cập & Lưu Lượng Request
			</h2>
			<p class="text-xs text-zinc-400">
				Theo dõi lượt truy cập trang, số lượng API request, độ trễ phản hồi và trạng thái xử lý theo thời gian thực.
			</p>
		</div>
		{#if trafficMetrics}
			<div class="flex items-center gap-2 text-[11px]">
				<span class="px-2.5 py-1 rounded-full bg-emerald-500/10 border border-emerald-500/25 text-emerald-300 font-semibold">
					Đang hoạt động (15p): {formatNum(trafficMetrics.realtime.activeVisitorsLast15m)} IP
				</span>
				<span class="px-2.5 py-1 rounded-full bg-sky-500/10 border border-sky-500/25 text-sky-300 font-mono font-semibold">
					{formatNum(trafficMetrics.realtime.requestsPerMinute)} req/phút
				</span>
			</div>
		{/if}
	</div>

	<!-- KPI CARDS -->
	<div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-4">
		<!-- Page Visits -->
		<div class="bg-zinc-900/30 border border-zinc-800/80 rounded-2xl p-5 shadow-xl flex flex-col justify-between">
			<div class="flex items-center justify-between">
				<span class="text-xs font-bold text-zinc-400 uppercase tracking-wider">Lượt truy cập</span>
				<span class="p-1.5 rounded-lg bg-indigo-500/10 text-indigo-400">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M15 12a3 3 0 11-6 0 3 3 0 016 0z" />
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M2.458 12C3.732 7.943 7.523 5 12 5c4.478 0 8.268 2.943 9.542 7-1.274 4.057-5.064 7-9.542 7-4.477 0-8.268-2.943-9.542-7z" />
					</svg>
				</span>
			</div>
			<div class="mt-3">
				<div class="text-2xl font-black font-mono text-indigo-400">
					{formatNum(trafficMetrics?.today.pageVisits)}
				</div>
				<div class="text-[11px] text-zinc-500 mt-1 flex items-center justify-between">
					<span>Hôm nay</span>
					<span class="text-zinc-300 font-mono">Tổng: {formatNum(trafficMetrics?.allTime.pageVisits)}</span>
				</div>
			</div>
		</div>

		<!-- Unique Visitors -->
		<div class="bg-zinc-900/30 border border-zinc-800/80 rounded-2xl p-5 shadow-xl flex flex-col justify-between">
			<div class="flex items-center justify-between">
				<span class="text-xs font-bold text-zinc-400 uppercase tracking-wider">Khách truy cập</span>
				<span class="p-1.5 rounded-lg bg-emerald-500/10 text-emerald-400">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M17 20h5v-2a3 3 0 00-5.356-1.857M17 20H7m10 0v-2c0-.656-.126-1.283-.356-1.857M7 20H2v-2a3 3 0 015.356-1.857M7 20v-2c0-.656.126-1.283.356-1.857m0 0a5.002 5.002 0 019.288 0M15 7a3 3 0 11-6 0 3 3 0 016 0z" />
					</svg>
				</span>
			</div>
			<div class="mt-3">
				<div class="text-2xl font-black font-mono text-emerald-400">
					{formatNum(trafficMetrics?.today.uniqueVisitors)}
				</div>
				<div class="text-[11px] text-zinc-500 mt-1 flex items-center justify-between">
					<span>IP duy nhất hôm nay</span>
					<span class="text-emerald-300 font-mono">{formatNum(trafficMetrics?.realtime.visitsLastHour)} / 1h</span>
				</div>
			</div>
		</div>

		<!-- Total API Requests -->
		<div class="bg-zinc-900/30 border border-zinc-800/80 rounded-2xl p-5 shadow-xl flex flex-col justify-between">
			<div class="flex items-center justify-between">
				<span class="text-xs font-bold text-zinc-400 uppercase tracking-wider">Yêu cầu (Request)</span>
				<span class="p-1.5 rounded-lg bg-sky-500/10 text-sky-400">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M13 10V3L4 14h7v7l9-11h-7z" />
					</svg>
				</span>
			</div>
			<div class="mt-3">
				<div class="text-2xl font-black font-mono text-sky-400">
					{formatNum(trafficMetrics?.today.totalRequests)}
				</div>
				<div class="text-[11px] text-zinc-500 mt-1 flex items-center justify-between">
					<span>1h qua: {formatNum(trafficMetrics?.realtime.requestsLastHour)}</span>
					<span class="text-zinc-300 font-mono">Tổng: {formatNum(trafficMetrics?.allTime.totalRequests)}</span>
				</div>
			</div>
		</div>

		<!-- Success Rate & Status Codes -->
		<div class="bg-zinc-900/30 border border-zinc-800/80 rounded-2xl p-5 shadow-xl flex flex-col justify-between">
			<div class="flex items-center justify-between">
				<span class="text-xs font-bold text-zinc-400 uppercase tracking-wider">Tỷ lệ thành công</span>
				<span class="p-1.5 rounded-lg bg-teal-500/10 text-teal-400">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 12l2 2 4-4m6 2a9 9 0 11-18 0 9 9 0 0118 0z" />
					</svg>
				</span>
			</div>
			<div class="mt-3">
				<div class="text-2xl font-black font-mono text-teal-400">
					{trafficMetrics ? trafficMetrics.allTime.successRatePercent.toFixed(1) : '100.0'}%
				</div>
				<div class="text-[11px] text-zinc-500 mt-1 flex items-center justify-between font-mono">
					<span class="text-amber-400">4xx: {formatNum(trafficMetrics?.today.error4xx)}</span>
					<span class="text-rose-400">5xx: {formatNum(trafficMetrics?.today.error5xx)}</span>
				</div>
			</div>
		</div>

		<!-- Response Latency & Share Stats -->
		<div class="bg-zinc-900/30 border border-zinc-800/80 rounded-2xl p-5 shadow-xl flex flex-col justify-between">
			<div class="flex items-center justify-between">
				<span class="text-xs font-bold text-zinc-400 uppercase tracking-wider">Độ trễ phản hồi</span>
				<span class="p-1.5 rounded-lg bg-amber-500/10 text-amber-400">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8v4l3 3m6-3a9 9 0 11-18 0 9 9 0 0118 0z" />
					</svg>
				</span>
			</div>
			<div class="mt-3">
				<div class="text-2xl font-black font-mono text-amber-400">
					{trafficMetrics?.realtime.avgLatencyMs ?? 0} <span class="text-xs font-normal text-zinc-400">ms</span>
				</div>
				<div class="text-[11px] text-zinc-500 mt-1 flex items-center justify-between font-mono">
					<span>P95: {trafficMetrics?.realtime.p95LatencyMs ?? 0}ms</span>
					<span>Max: {trafficMetrics?.realtime.maxLatencyMs ?? 0}ms</span>
				</div>
			</div>
		</div>
	</div>

	<!-- TRAFFIC TIMELINE CHART + SHARE TRAFFIC -->
	<div class="grid grid-cols-1 lg:grid-cols-3 gap-6">
		<!-- Chart -->
		<div class="lg:col-span-2 bg-zinc-900/30 border border-zinc-800/80 rounded-2xl p-6 shadow-xl space-y-4">
			<div class="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
				<div>
					<h3 class="text-sm font-bold text-zinc-200">Biểu đồ Lưu lượng Request & Truy cập</h3>
					<p class="text-[11px] text-zinc-500">
						<span class="inline-block w-2 h-2 rounded-sm bg-sky-500 mr-1"></span>API Requests
						<span class="inline-block w-2 h-2 rounded-sm bg-emerald-400 ml-3 mr-1"></span>Lượt truy cập trang
					</p>
				</div>

				<div class="flex items-center gap-1 bg-zinc-950 border border-zinc-800 rounded-xl p-1 text-xs self-start">
					<button
						type="button"
						onclick={() => (chartMode = '30m')}
						class="px-3 py-1 rounded-lg font-medium transition cursor-pointer {chartMode === '30m' ? 'bg-sky-600/25 text-sky-300 border border-sky-500/30' : 'text-zinc-400 hover:text-zinc-200'}"
					>
						30 phút gần nhất
					</button>
					<button
						type="button"
						onclick={() => (chartMode = '14d')}
						class="px-3 py-1 rounded-lg font-medium transition cursor-pointer {chartMode === '14d' ? 'bg-sky-600/25 text-sky-300 border border-sky-500/30' : 'text-zinc-400 hover:text-zinc-200'}"
					>
						14 ngày qua
					</button>
				</div>
			</div>

			{#if chartPoints.length === 0}
				<div class="h-44 flex items-center justify-center text-xs text-zinc-500">
					Chưa có dữ liệu lưu lượng.
				</div>
			{:else}
				{@const displayPt = hoveredPoint || chartPoints[chartPoints.length - 1]}
				<div class="flex flex-wrap items-center justify-between gap-2 px-3 py-2 rounded-xl bg-zinc-950/60 border border-zinc-800/70 text-[11px]">
					<span class="font-mono text-zinc-400">
						{hoveredPoint ? 'Đang chọn' : 'Mới nhất'}: <strong class="text-zinc-200">{displayPt?.label}</strong>
					</span>
					<div class="flex items-center gap-3 font-mono">
						<span class="text-sky-400">Request: <strong>{formatNum(displayPt?.requests)}</strong></span>
						<span class="text-emerald-400">Truy cập: <strong>{formatNum(displayPt?.visits)}</strong></span>
					</div>
				</div>

				<div class="pt-14 pb-1 overflow-visible">
					<div class="flex items-end gap-1 h-44 w-full border-b border-zinc-800 pb-1">
						{#each chartPoints as pt, i}
							{@const reqHeight = pt.requests > 0 ? Math.max(6, (pt.requests / maxChartVal) * 100) : 2}
							{@const visitHeight = pt.visits > 0 ? Math.max(6, (pt.visits / maxChartVal) * 100) : 0}
							{@const tooltipPosClass = i < 3 ? 'left-0' : i >= chartPoints.length - 3 ? 'right-0' : 'left-1/2 -translate-x-1/2'}
							<button
								type="button"
								onmouseenter={() => (hoveredPoint = pt)}
								onmouseleave={() => (hoveredPoint = null)}
								onclick={() => (hoveredPoint = hoveredPoint?.label === pt.label ? null : pt)}
								class="flex-1 flex flex-col items-center justify-end h-full group relative cursor-pointer focus:outline-none"
							>
								<div class="absolute -top-14 {tooltipPosClass} opacity-0 group-hover:opacity-100 transition pointer-events-none bg-zinc-950/95 border border-zinc-700 px-2.5 py-1.5 rounded-lg text-[10px] text-zinc-200 whitespace-nowrap z-30 shadow-2xl text-left">
									<div class="font-bold text-zinc-400">{pt.label}</div>
									<div class="text-sky-400">Request: {pt.requests}</div>
									<div class="text-emerald-400">Truy cập: {pt.visits}</div>
								</div>

								<div class="w-full flex items-end justify-center gap-0.5 h-full">
									<div
										class="w-full max-w-[10px] rounded-t bg-sky-500/80 group-hover:bg-sky-400 transition-all"
										style="height: {reqHeight}%;"
									></div>
									{#if visitHeight > 0}
										<div
											class="w-full max-w-[10px] rounded-t bg-emerald-400/85 group-hover:bg-emerald-300 transition-all"
											style="height: {visitHeight}%;"
										></div>
									{/if}
								</div>
							</button>
						{/each}
					</div>
					<div class="flex justify-between text-[10px] text-zinc-500 font-mono mt-1.5">
						<span>{chartPoints[0]?.label}</span>
						<span>{chartPoints[Math.floor(chartPoints.length / 2)]?.label}</span>
						<span>{chartPoints[chartPoints.length - 1]?.label}</span>
					</div>
				</div>
			{/if}
		</div>

		<!-- Share & Public Upload + Top Pages Summary -->
		<div class="bg-zinc-900/30 border border-zinc-800/80 rounded-2xl p-6 shadow-xl space-y-5">
			<div>
				<h3 class="text-sm font-bold text-zinc-200 mb-3">Thống kê Chia sẻ & Trang truy cập</h3>
				<div class="grid grid-cols-3 gap-2 text-center">
					<div class="p-3 rounded-xl bg-zinc-950/60 border border-zinc-800/70">
						<div class="text-lg font-black font-mono text-sky-400">{formatNum(trafficMetrics?.shareStats.activeLinks)}</div>
						<div class="text-[10px] text-zinc-500 mt-0.5">Link chia sẻ</div>
					</div>
					<div class="p-3 rounded-xl bg-zinc-950/60 border border-zinc-800/70">
						<div class="text-lg font-black font-mono text-indigo-400">{formatNum(trafficMetrics?.shareStats.totalShareDownloads)}</div>
						<div class="text-[10px] text-zinc-500 mt-0.5">Lượt tải về</div>
					</div>
					<div class="p-3 rounded-xl bg-zinc-950/60 border border-zinc-800/70">
						<div class="text-lg font-black font-mono text-emerald-400">{formatNum(trafficMetrics?.shareStats.totalShareUploads)}</div>
						<div class="text-[10px] text-zinc-500 mt-0.5">Lượt tải lên</div>
					</div>
				</div>
			</div>

			<div class="space-y-2">
				<h4 class="text-xs font-semibold text-zinc-400 uppercase tracking-wider">Trang được truy cập nhiều</h4>
				{#if !trafficMetrics?.topPages?.length}
					<p class="text-xs text-zinc-500 py-3">Chưa ghi nhận lượt truy cập trang nào.</p>
				{:else}
					<div class="space-y-1.5">
						{#each trafficMetrics.topPages as p}
							<div class="flex items-center justify-between px-3 py-2 rounded-xl bg-zinc-950/50 border border-zinc-800/60 text-xs">
								<span class="font-mono text-zinc-300 truncate">{p.path}</span>
								<span class="font-mono font-bold text-emerald-400 shrink-0 ml-2">{formatNum(p.visits)}</span>
							</div>
						{/each}
					</div>
				{/if}
			</div>
		</div>
	</div>

	<!-- TOP ENDPOINTS & RECENT REQUESTS LOG -->
	<div class="grid grid-cols-1 lg:grid-cols-2 gap-6">
		<!-- Top Endpoints -->
		<div class="bg-zinc-900/30 border border-zinc-800/80 rounded-2xl p-6 shadow-xl space-y-3">
			<h3 class="text-sm font-bold text-zinc-200">Top Endpoint được gọi nhiều nhất</h3>
			{#if !trafficMetrics?.topEndpoints?.length}
				<p class="text-xs text-zinc-500 py-6 text-center">Chưa có dữ liệu endpoint.</p>
			{:else}
				<div class="space-y-2">
					{#each trafficMetrics.topEndpoints as ep}
						<div class="flex items-center justify-between gap-3 px-3 py-2 rounded-xl bg-zinc-950/60 border border-zinc-800/70 text-xs">
							<span class="font-mono text-zinc-200 truncate">{ep.endpoint}</span>
							<div class="flex items-center gap-3 shrink-0 font-mono">
								<span class="text-zinc-500 text-[11px]">{ep.avgLatencyMs}ms</span>
								<span class="font-bold text-sky-400">{formatNum(ep.count)}</span>
							</div>
						</div>
					{/each}
				</div>
			{/if}
		</div>

		<!-- Recent Requests -->
		<div class="bg-zinc-900/30 border border-zinc-800/80 rounded-2xl p-6 shadow-xl space-y-3">
			<h3 class="text-sm font-bold text-zinc-200">Nhật ký Request gần đây</h3>
			{#if !trafficMetrics?.recentRequests?.length}
				<p class="text-xs text-zinc-500 py-6 text-center">Chưa có request nào được ghi nhận.</p>
			{:else}
				<div class="space-y-1.5 max-h-64 overflow-y-auto pr-1">
					{#each trafficMetrics.recentRequests as req}
						<div class="flex items-center justify-between gap-2 px-3 py-2 rounded-xl bg-zinc-950/60 border border-zinc-800/70 text-[11px]">
							<div class="flex items-center gap-2 min-w-0">
								<span class="px-1.5 py-0.5 rounded border font-mono font-bold text-[10px] shrink-0 {methodBadgeClass(req.method)}">
									{req.method}
								</span>
								<span class="font-mono text-zinc-300 truncate">{req.path}</span>
							</div>
							<div class="flex items-center gap-2.5 shrink-0 font-mono">
								<span class="font-bold {statusBadgeClass(req.status)}">{req.status}</span>
								<span class="text-zinc-400">{req.latencyMs}ms</span>
								<span class="hidden sm:inline text-zinc-500">{req.clientIp}</span>
								<span class="text-zinc-600">{formatTime(req.timestamp)}</span>
							</div>
						</div>
					{/each}
				</div>
			{/if}
		</div>
	</div>
</div>
