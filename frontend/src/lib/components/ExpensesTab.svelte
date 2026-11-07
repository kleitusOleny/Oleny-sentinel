<script lang="ts">
	import { onMount } from 'svelte';

	export interface ExpenseCategory {
		id: string;
		name: string;
		color: string;
		icon: string;
		budgetLimit: number;
		isDefault?: boolean;
	}

	export interface ExpenseTransaction {
		id: string;
		amount: number;
		type: 'EXPENSE' | 'INCOME';
		categoryId: string;
		categoryName?: string;
		date: string;
		description: string;
		source: 'MANUAL' | 'MBBANK_EMAIL';
		accountNumber?: string;
		emailMessageId?: string;
		createdAt?: number;
	}

	export interface CategoryProgress {
		categoryId: string;
		name: string;
		color: string;
		icon: string;
		spent: number;
		budgetLimit: number;
		percentage: number;
		remaining: number;
		transactionCount: number;
	}

	export interface ExpenseOverview {
		month: string;
		totalSpent: number;
		totalIncome: number;
		totalBudget: number;
		remainingBudget: number;
		budgetUsagePercent: number;
		categories: CategoryProgress[];
		dailySpending: Record<string, number>;
		recentTransactions: ExpenseTransaction[];
	}

	export interface ExpenseSettings {
		emailAccount: string;
		emailPassword?: string;
		imapHost: string;
		imapPort: number;
		imapSsl: boolean;
		senderFilter: string;
		subjectFilter: string;
		autoSyncEnabled: boolean;
		syncIntervalMinutes: number;
		lastSyncTime?: string;
		lastSyncStatus?: string;
		lastSyncError?: string;
		totalSyncedCount?: number;
	}

	interface Props {
		apiBase?: string;
	}

	let { apiBase = '/api' }: Props = $props();

	// Navigation sub-tabs within Expenses
	let activeSubTab = $state<'overview' | 'calendar' | 'transactions' | 'settings'>('overview');

	// Current month filter (YYYY-MM)
	const now = new Date();
	const currentYearMonth = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
	let selectedMonth = $state(currentYearMonth);

	// Data states
	let overview = $state<ExpenseOverview | null>(null);
	let categories = $state<ExpenseCategory[]>([]);
	let transactions = $state<ExpenseTransaction[]>([]);
	let settings = $state<ExpenseSettings>({
		emailAccount: '',
		emailPassword: '',
		imapHost: 'imap.gmail.com',
		imapPort: 993,
		imapSsl: true,
		senderFilter: 'mbbank.com.vn',
		subjectFilter: '',
		autoSyncEnabled: false,
		syncIntervalMinutes: 15
	});

	let isLoading = $state(false);
	let isSyncing = $state(false);
	let isTestingConnection = $state(false);
	let toastMessage = $state<{ type: 'success' | 'error' | 'info'; text: string } | null>(null);

	// Transaction filters
	let transactionSearch = $state('');
	let transactionCategoryFilter = $state('all');
	let transactionTypeFilter = $state('all');

	// Modals
	let showTransactionModal = $state(false);
	let isEditingTx = $state(false);
	let txForm = $state<{
		id?: string;
		amount: number;
		type: 'EXPENSE' | 'INCOME';
		categoryId: string;
		date: string;
		time: string;
		description: string;
	}>({
		amount: 0,
		type: 'EXPENSE',
		categoryId: 'food',
		date: now.toISOString().slice(0, 10),
		time: `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`,
		description: ''
	});

	// Category budget editing modal
	let showBudgetModal = $state(false);
	let editingCategory = $state<ExpenseCategory | null>(null);
	let budgetEditLimit = $state(0);

	// Category manage modal (add / edit category)
	let showCategoryManageModal = $state(false);
	let isEditingCategoryItem = $state(false);
	let categoryForm = $state<{
		id?: string;
		name: string;
		budgetLimit: number;
		color: string;
		icon: string;
	}>({
		name: '',
		budgetLimit: 1000000,
		color: '#6366f1',
		icon: 'tag'
	});

	// Delete confirmation
	let showDeleteConfirm = $state(false);
	let txToDelete = $state<ExpenseTransaction | null>(null);

	// Calendar state
	let calendarSelectedDate = $state<string | null>(null);
	let showDayDetailModal = $state(false);

	function showToast(text: string, type: 'success' | 'error' | 'info' = 'success') {
		toastMessage = { type, text };
		setTimeout(() => {
			if (toastMessage?.text === text) {
				toastMessage = null;
			}
		}, 4000);
	}

	function formatVND(amount: number | undefined): string {
		if (amount === undefined || isNaN(amount)) return '0 ₫';
		return new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' }).format(amount);
	}

	function formatCompactVND(amount: number): string {
		if (amount >= 1_000_000_000) {
			return `${(amount / 1_000_000_000).toFixed(1)}B ₫`;
		}
		if (amount >= 1_000_000) {
			return `${(amount / 1_000_000).toFixed(1)}M ₫`;
		}
		if (amount >= 1_000) {
			return `${(amount / 1_000).toFixed(0)}k ₫`;
		}
		return `${amount} ₫`;
	}

	// Fetch all data
	async function loadAllData() {
		isLoading = true;
		try {
			await Promise.all([
				fetchOverview(),
				fetchCategories(),
				fetchTransactions(),
				fetchSettings()
			]);
		} catch (err: any) {
			showToast(err.message || 'Lỗi khi tải dữ liệu chi tiêu', 'error');
		} finally {
			isLoading = false;
		}
	}

	async function fetchOverview() {
		try {
			const res = await fetch(`${apiBase}/expenses/overview?month=${selectedMonth}`);
			if (res.ok) {
				overview = await res.json();
			}
		} catch (e) {
			console.error(e);
		}
	}

	async function fetchCategories() {
		try {
			const res = await fetch(`${apiBase}/expenses/categories`);
			if (res.ok) {
				categories = await res.json();
			}
		} catch (e) {
			console.error(e);
		}
	}

	async function fetchTransactions() {
		try {
			const res = await fetch(`${apiBase}/expenses/transactions?month=${selectedMonth}`);
			if (res.ok) {
				transactions = await res.json();
			}
		} catch (e) {
			console.error(e);
		}
	}

	async function fetchSettings() {
		try {
			const res = await fetch(`${apiBase}/expenses/settings`);
			if (res.ok) {
				settings = await res.json();
			}
		} catch (e) {
			console.error(e);
		}
	}

	// Month change handler
	function changeMonth(offset: number) {
		const [y, m] = selectedMonth.split('-').map(Number);
		const d = new Date(y, m - 1 + offset, 1);
		selectedMonth = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
		loadAllData();
	}

	// Transaction CRUD
	function openCreateTransactionModal(presetDate?: string) {
		isEditingTx = false;
		const targetDate = presetDate || new Date().toISOString().slice(0, 10);
		txForm = {
			amount: 0,
			type: 'EXPENSE',
			categoryId: categories[0]?.id || 'food',
			date: targetDate,
			time: `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`,
			description: ''
		};
		showTransactionModal = true;
	}

	function openEditTransactionModal(tx: ExpenseTransaction) {
		isEditingTx = true;
		const [d, t] = (tx.date || '').split(' ');
		txForm = {
			id: tx.id,
			amount: tx.amount,
			type: tx.type,
			categoryId: tx.categoryId || 'other',
			date: d || new Date().toISOString().slice(0, 10),
			time: t ? t.slice(0, 5) : '12:00',
			description: tx.description
		};
		showTransactionModal = true;
	}

	async function saveTransaction() {
		if (txForm.amount <= 0) {
			showToast('Số tiền phải lớn hơn 0', 'error');
			return;
		}
		if (!txForm.description.trim()) {
			showToast('Vui lòng nhập nội dung chi tiêu', 'error');
			return;
		}

		const fullDate = `${txForm.date} ${txForm.time.length === 5 ? txForm.time + ':00' : txForm.time}`;
		const payload = {
			amount: txForm.amount,
			type: txForm.type,
			categoryId: txForm.categoryId,
			date: fullDate,
			description: txForm.description.trim()
		};

		try {
			let res: Response;
			if (isEditingTx && txForm.id) {
				res = await fetch(`${apiBase}/expenses/transactions/${txForm.id}`, {
					method: 'PUT',
					headers: { 'Content-Type': 'application/json' },
					body: JSON.stringify(payload)
				});
			} else {
				res = await fetch(`${apiBase}/expenses/transactions`, {
					method: 'POST',
					headers: { 'Content-Type': 'application/json' },
					body: JSON.stringify(payload)
				});
			}

			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Lỗi khi lưu giao dịch');
			}

			showToast(isEditingTx ? 'Cập nhật giao dịch thành công' : 'Đã thêm giao dịch mới');
			showTransactionModal = false;
			await loadAllData();
		} catch (err: any) {
			showToast(err.message, 'error');
		}
	}

	function confirmDeleteTransaction(tx: ExpenseTransaction) {
		txToDelete = tx;
		showDeleteConfirm = true;
	}

	async function deleteTransaction() {
		if (!txToDelete) return;
		try {
			const res = await fetch(`${apiBase}/expenses/transactions/${txToDelete.id}`, {
				method: 'DELETE'
			});
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Lỗi khi xóa giao dịch');
			}
			showToast('Đã xóa giao dịch thành công');
			showDeleteConfirm = false;
			txToDelete = null;
			await loadAllData();
		} catch (err: any) {
			showToast(err.message, 'error');
		}
	}

	// Edit Budget Limit for category
	function openEditBudgetModal(cat: ExpenseCategory | CategoryProgress) {
		const catId = (cat as any).categoryId || (cat as any).id;
		const found = categories.find((c) => c.id === catId);
		editingCategory = found || {
			id: catId,
			name: cat.name,
			budgetLimit: cat.budgetLimit,
			color: cat.color || '#6366f1',
			icon: cat.icon || 'tag',
			isDefault: false
		};
		budgetEditLimit = cat.budgetLimit;
		showBudgetModal = true;
	}

	async function saveBudgetLimit() {
		if (!editingCategory) return;
		const catId = editingCategory.id || (editingCategory as any).categoryId;
		if (!catId) {
			showToast('Không tìm thấy ID danh mục', 'error');
			return;
		}
		try {
			const payload = {
				id: catId,
				name: editingCategory.name,
				budgetLimit: Number(budgetEditLimit),
				color: editingCategory.color || '#6366f1',
				icon: editingCategory.icon || 'tag',
				isDefault: Boolean(editingCategory.isDefault)
			};
			const res = await fetch(`${apiBase}/expenses/categories/${encodeURIComponent(catId)}`, {
				method: 'PUT',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify(payload)
			});
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Lỗi khi lưu hạn mức');
			}
			showToast(`Đã cập nhật hạn mức cho "${editingCategory.name}"`);
			showBudgetModal = false;
			editingCategory = null;
			await loadAllData();
		} catch (err: any) {
			showToast(err.message, 'error');
		}
	}

	// Category Manage (Add / Edit full category)
	function openAddCategoryModal() {
		isEditingCategoryItem = false;
		categoryForm = {
			name: '',
			budgetLimit: 1000000,
			color: '#6366f1',
			icon: 'tag'
		};
		showCategoryManageModal = true;
	}

	function openEditCategoryModal(cat: ExpenseCategory | CategoryProgress) {
		const catId = (cat as any).categoryId || (cat as any).id;
		const existing = categories.find((c) => c.id === catId) || cat;
		isEditingCategoryItem = true;
		categoryForm = {
			id: catId,
			name: existing.name,
			budgetLimit: existing.budgetLimit,
			color: existing.color || '#6366f1',
			icon: existing.icon || 'tag'
		};
		showCategoryManageModal = true;
	}

	async function saveCategoryItem() {
		if (!categoryForm.name.trim()) {
			showToast('Vui lòng nhập tên danh mục', 'error');
			return;
		}

		try {
			const payload = {
				id: categoryForm.id || undefined,
				name: categoryForm.name.trim(),
				budgetLimit: Number(categoryForm.budgetLimit) || 0,
				color: categoryForm.color || '#6366f1',
				icon: categoryForm.icon || 'tag',
				isDefault: false
			};
			let res: Response;
			if (isEditingCategoryItem && categoryForm.id) {
				res = await fetch(`${apiBase}/expenses/categories/${encodeURIComponent(categoryForm.id)}`, {
					method: 'PUT',
					headers: { 'Content-Type': 'application/json' },
					body: JSON.stringify(payload)
				});
			} else {
				res = await fetch(`${apiBase}/expenses/categories`, {
					method: 'POST',
					headers: { 'Content-Type': 'application/json' },
					body: JSON.stringify(payload)
				});
			}
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Lỗi khi lưu danh mục');
			}
			showToast(isEditingCategoryItem ? 'Cập nhật danh mục thành công' : 'Đã thêm danh mục mới');
			showCategoryManageModal = false;
			await loadAllData();
		} catch (err: any) {
			showToast(err.message, 'error');
		}
	}

	async function deleteCategory(id: string) {
		if (!confirm('Bạn có chắc chắn muốn xóa danh mục này? Các giao dịch thuộc danh mục sẽ chuyển thành "Khác".')) {
			return;
		}
		try {
			const res = await fetch(`${apiBase}/expenses/categories/${id}`, { method: 'DELETE' });
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Lỗi khi xóa danh mục');
			}
			showToast('Đã xóa danh mục thành công');
			await loadAllData();
		} catch (err: any) {
			showToast(err.message, 'error');
		}
	}

	// Email MB Bank sync & settings
	async function saveEmailSettings() {
		try {
			const res = await fetch(`${apiBase}/expenses/settings`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify(settings)
			});
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Lỗi khi lưu cấu hình');
			}
			showToast('Đã lưu cấu hình tài khoản email MB Bank');
			settings = data.settings;
		} catch (err: any) {
			showToast(err.message, 'error');
		}
	}

	async function testEmailConnection() {
		if (!settings.emailAccount || !settings.emailPassword) {
			showToast('Vui lòng điền tài khoản và mật khẩu email trước khi kiểm tra.', 'error');
			return;
		}
		isTestingConnection = true;
		try {
			// Save settings first to make sure server has the current input
			await fetch(`${apiBase}/expenses/settings`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify(settings)
			});

			const res = await fetch(`${apiBase}/expenses/test-mail`, { method: 'POST' });
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Không thể kết nối đến máy chủ mail');
			}
			showToast('Kết nối tài khoản email thành công!', 'success');
		} catch (err: any) {
			showToast(err.message, 'error');
		} finally {
			isTestingConnection = false;
		}
	}

	async function syncMbBankEmails() {
		isSyncing = true;
		try {
			const res = await fetch(`${apiBase}/expenses/sync-mail`, { method: 'POST' });
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Lỗi khi đồng bộ email MB Bank');
			}
			showToast(data.message || 'Đồng bộ mail hoàn tất!');
			await loadAllData();
		} catch (err: any) {
			showToast(err.message, 'error');
		} finally {
			isSyncing = false;
		}
	}

	// Calendar calculation
	let calendarMonthData = $derived.by(() => {
		const [y, m] = selectedMonth.split('-').map(Number);
		const firstDay = new Date(y, m - 1, 1);
		const lastDay = new Date(y, m, 0);
		const daysInMonth = lastDay.getDate();

		// Monday-based index (0 = Monday, 6 = Sunday)
		let startDayOfWeek = firstDay.getDay() - 1;
		if (startDayOfWeek === -1) startDayOfWeek = 6;

		const days = [];
		// Padding days from previous month
		const prevMonthLastDay = new Date(y, m - 1, 0).getDate();
		for (let i = startDayOfWeek - 1; i >= 0; i--) {
			const dayNum = prevMonthLastDay - i;
			const prevMonthStr = m - 1 === 0 ? `${y - 1}-12` : `${y}-${String(m - 1).padStart(2, '0')}`;
			days.push({
				dateStr: `${prevMonthStr}-${String(dayNum).padStart(2, '0')}`,
				dayNumber: dayNum,
				isCurrentMonth: false,
				spent: 0
			});
		}

		// Current month days
		for (let i = 1; i <= daysInMonth; i++) {
			const dateStr = `${selectedMonth}-${String(i).padStart(2, '0')}`;
			const spent = overview?.dailySpending?.[dateStr] || 0;
			days.push({
				dateStr,
				dayNumber: i,
				isCurrentMonth: true,
				spent
			});
		}

		// Padding days for next month to complete grid (multiples of 7)
		const remaining = 7 - (days.length % 7);
		if (remaining < 7) {
			const nextMonthStr = m === 12 ? `${y + 1}-01` : `${y}-${String(m + 1).padStart(2, '0')}`;
			for (let i = 1; i <= remaining; i++) {
				days.push({
					dateStr: `${nextMonthStr}-${String(i).padStart(2, '0')}`,
					dayNumber: i,
					isCurrentMonth: false,
					spent: 0
				});
			}
		}

		return days;
	});

	// Filtered transactions
	let filteredTransactions = $derived.by(() => {
		return transactions.filter((t) => {
			if (transactionCategoryFilter !== 'all' && t.categoryId !== transactionCategoryFilter) {
				return false;
			}
			if (transactionTypeFilter !== 'all' && t.type !== transactionTypeFilter) {
				return false;
			}
			if (transactionSearch.trim()) {
				const q = transactionSearch.toLowerCase();
				const desc = (t.description || '').toLowerCase();
				const cat = (t.categoryName || '').toLowerCase();
				const acc = (t.accountNumber || '').toLowerCase();
				if (!desc.contains(q) && !cat.contains(q) && !acc.contains(q)) {
					return false;
				}
			}
			return true;
		});
	});

	// Transactions on selected calendar day
	let dayTransactions = $derived.by(() => {
		if (!calendarSelectedDate) return [];
		return transactions.filter((t) => t.date && t.date.startsWith(calendarSelectedDate!));
	});

		let dailyEntries = $derived(Object.entries(overview?.dailySpending || {}));
	let maxDaily = $derived(Math.max(1, ...dailyEntries.map(e => e[1])));

	function handleDayClick(dateStr: string) {
		calendarSelectedDate = dateStr;
		showDayDetailModal = true;
	}

	onMount(() => {
		loadAllData();
	});
</script>

<!-- TOAST NOTIFICATION -->
{#if toastMessage}
	<div class="fixed top-5 right-5 z-50 flex items-center gap-3 px-4 py-3 rounded-xl border shadow-2xl backdrop-blur-xl animate-in fade-in slide-in-from-top-3 duration-200 {toastMessage.type === 'error' ? 'bg-rose-950/80 border-rose-800 text-rose-200' : toastMessage.type === 'info' ? 'bg-blue-950/80 border-blue-800 text-blue-200' : 'bg-emerald-950/80 border-emerald-800 text-emerald-200'}">
		{#if toastMessage.type === 'error'}
			<svg xmlns="http://www.w3.org/2000/svg" class="w-5 h-5 text-rose-400 shrink-0" fill="none" viewBox="0 0 24 24" stroke="currentColor">
				<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v2m0 4h.01m-6.938 4h13.856c1.54 0 2.502-1.667 1.732-3L13.732 4c-.77-1.333-2.694-1.333-3.464 0L3.34 16c-.77 1.333.192 3 1.732 3z" />
			</svg>
		{:else}
			<svg xmlns="http://www.w3.org/2000/svg" class="w-5 h-5 text-emerald-400 shrink-0" fill="none" viewBox="0 0 24 24" stroke="currentColor">
				<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M5 13l4 4L19 7" />
			</svg>
		{/if}
		<span class="text-sm font-medium">{toastMessage.text}</span>
	</div>
{/if}

<div class="space-y-6">
	<!-- TOP HEADER / ACTION BAR -->
	<div class="flex flex-col md:flex-row md:items-center justify-between gap-4 p-5 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl">
		<div class="flex items-center gap-4">
			<div class="w-12 h-12 rounded-2xl bg-gradient-to-tr from-emerald-600/30 via-indigo-600/30 to-violet-600/30 border border-emerald-500/30 flex items-center justify-center text-emerald-400 shadow-lg shadow-emerald-950/40">
				<svg xmlns="http://www.w3.org/2000/svg" class="w-6 h-6" fill="none" viewBox="0 0 24 24" stroke="currentColor">
					<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8c-1.657 0-3 .895-3 2s1.343 2 3 2 3 .895 3 2-1.343 2-3 2m0-8c1.11 0 2.08.402 2.599 1M12 8V7m0 1v8m0 0v1m0-1c-1.11 0-2.08-.402-2.599-1M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
				</svg>
			</div>
			<div>
				<h1 class="text-xl font-bold bg-gradient-to-r from-emerald-400 via-teal-300 to-indigo-300 bg-clip-text text-transparent flex items-center gap-2">
					Quản Lý Chi Tiêu & Ngân Sách
					{#if settings.lastSyncStatus === 'SUCCESS'}
						<span class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-semibold bg-emerald-500/10 text-emerald-400 border border-emerald-500/20" title="MB Bank đã đồng bộ">
							<span class="w-1.5 h-1.5 rounded-full bg-emerald-400 animate-pulse"></span>
							MB Bank
						</span>
					{/if}
				</h1>
				<p class="text-xs text-zinc-400 mt-0.5">Theo dõi hạn mức từng mục, xem lịch chi tiêu và tự động đọc email biến động số dư từ MB Bank.</p>
			</div>
		</div>

		<!-- ACTION BUTTONS & MONTH SELECTOR -->
		<div class="flex flex-wrap items-center gap-2">
			<!-- Month Navigator -->
			<div class="flex items-center rounded-xl bg-zinc-950/80 border border-zinc-800 p-1">
				<button onclick={() => changeMonth(-1)} class="p-1.5 rounded-lg text-zinc-400 hover:text-zinc-100 hover:bg-zinc-800 transition" title="Tháng trước">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M15 19l-7-7 7-7" />
					</svg>
				</button>
				<input
					type="month"
					bind:value={selectedMonth}
					onchange={() => loadAllData()}
					class="bg-transparent text-xs font-semibold text-zinc-200 px-2 py-1 outline-none cursor-pointer focus:ring-0"
				/>
				<button onclick={() => changeMonth(1)} class="p-1.5 rounded-lg text-zinc-400 hover:text-zinc-100 hover:bg-zinc-800 transition" title="Tháng sau">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 5l7 7-7 7" />
					</svg>
				</button>
			</div>

			<!-- MB Bank Sync Button -->
			<button
				onclick={syncMbBankEmails}
				disabled={isSyncing}
				class="flex items-center gap-2 px-3 py-2 rounded-xl text-xs font-medium bg-gradient-to-r from-blue-600 to-indigo-600 hover:from-blue-500 hover:to-indigo-500 text-white shadow-lg shadow-blue-900/30 border border-blue-400/30 transition disabled:opacity-50"
				title="Đọc email MB Bank ngay lập tức"
			>
				<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4 {isSyncing ? 'animate-spin' : ''}" fill="none" viewBox="0 0 24 24" stroke="currentColor">
					<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M4 4v5h.582m15.356 2A8.001 8.001 0 004.582 9m0 0H9m11 11v-5h-.581m0 0a8.003 8.003 0 01-15.357-2m15.357 2H15" />
				</svg>
				<span>{isSyncing ? 'Đang đọc mail...' : 'Đồng bộ MB Bank'}</span>
			</button>

			<!-- Add Transaction Button -->
			<button
				onclick={() => openCreateTransactionModal()}
				class="flex items-center gap-2 px-3.5 py-2 rounded-xl text-xs font-semibold bg-emerald-600 hover:bg-emerald-500 text-white shadow-lg shadow-emerald-950/40 border border-emerald-400/30 transition"
			>
				<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
					<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 4v16m8-8H4" />
				</svg>
				<span>Thêm chi tiêu</span>
			</button>
		</div>
	</div>

	<!-- SUB-NAV TABS -->
	<div class="flex items-center gap-2 border-b border-zinc-800/80 pb-2 overflow-x-auto select-none">
		<button
			onclick={() => (activeSubTab = 'overview')}
			class="flex items-center gap-2 px-4 py-2 rounded-xl text-xs font-medium transition {activeSubTab === 'overview' ? 'bg-indigo-600/20 text-indigo-300 border border-indigo-500/30' : 'text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800/40'}"
		>
			<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
				<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M4 6a2 2 0 012-2h2a2 2 0 012 2v2a2 2 0 01-2 2H6a2 2 0 01-2-2V6zM14 6a2 2 0 012-2h2a2 2 0 012 2v2a2 2 0 01-2 2h-2a2 2 0 01-2-2V6zM4 16a2 2 0 012-2h2a2 2 0 012 2v2a2 2 0 01-2 2H6a2 2 0 01-2-2v-2zM14 16a2 2 0 012-2h2a2 2 0 012 2v2a2 2 0 01-2 2h-2a2 2 0 01-2-2v-2z" />
			</svg>
			<span>Tổng quan & Hạn mức</span>
		</button>

		<button
			onclick={() => (activeSubTab = 'calendar')}
			class="flex items-center gap-2 px-4 py-2 rounded-xl text-xs font-medium transition {activeSubTab === 'calendar' ? 'bg-indigo-600/20 text-indigo-300 border border-indigo-500/30' : 'text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800/40'}"
		>
			<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
				<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M8 7V3m8 4V3m-9 8h10M5 21h14a2 2 0 002-2V7a2 2 0 00-2-2H5a2 2 0 00-2 2v12a2 2 0 002 2z" />
			</svg>
			<span>Lịch thống kê</span>
		</button>

		<button
			onclick={() => (activeSubTab = 'transactions')}
			class="flex items-center gap-2 px-4 py-2 rounded-xl text-xs font-medium transition {activeSubTab === 'transactions' ? 'bg-indigo-600/20 text-indigo-300 border border-indigo-500/30' : 'text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800/40'}"
		>
			<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
				<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 5H7a2 2 0 00-2 2v12a2 2 0 002 2h10a2 2 0 002-2V7a2 2 0 00-2-2h-2M9 5a2 2 0 002 2h2a2 2 0 002-2M9 5a2 2 0 012-2h2a2 2 0 012 2" />
			</svg>
			<span>Lịch sử giao dịch ({transactions.length})</span>
		</button>

		<button
			onclick={() => (activeSubTab = 'settings')}
			class="flex items-center gap-2 px-4 py-2 rounded-xl text-xs font-medium transition {activeSubTab === 'settings' ? 'bg-indigo-600/20 text-indigo-300 border border-indigo-500/30' : 'text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800/40'}"
		>
			<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
				<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M3 8l7.89 5.26a2 2 0 002.22 0L21 8M5 19h14a2 2 0 002-2V7a2 2 0 00-2-2H5a2 2 0 00-2 2v10a2 2 0 002 2z" />
			</svg>
			<span>Cấu hình Email MB Bank</span>
		</button>
	</div>

	<!-- TAB 1: OVERVIEW & BUDGETS -->
	{#if activeSubTab === 'overview'}
		<div class="space-y-6">
			<!-- TOP KPI SUMMARY CARDS -->
			<div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
				<!-- Total Spent Card -->
				<div class="p-5 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl relative overflow-hidden group">
					<div class="absolute -right-4 -bottom-4 w-24 h-24 bg-rose-500/10 rounded-full blur-2xl group-hover:bg-rose-500/20 transition-all"></div>
					<div class="flex items-center justify-between text-zinc-400 text-xs font-medium mb-2">
						<span>Tổng chi tiêu ({selectedMonth})</span>
						<span class="w-7 h-7 rounded-lg bg-rose-500/10 text-rose-400 flex items-center justify-center">
							<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
								<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 14l-7 7m0 0l-7-7m7 7V3" />
							</svg>
						</span>
					</div>
					<div class="text-2xl font-black text-rose-400 tracking-tight">
						{formatVND(overview?.totalSpent || 0)}
					</div>
					<div class="mt-2 text-[11px] text-zinc-500 flex items-center justify-between">
						<span>{transactions.filter(t => t.type === 'EXPENSE').length} khoản chi</span>
						<span>{(overview?.budgetUsagePercent || 0).toFixed(1)}% ngân sách</span>
					</div>
				</div>

				<!-- Total Budget Card -->
				<div class="p-5 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl relative overflow-hidden group">
					<div class="absolute -right-4 -bottom-4 w-24 h-24 bg-indigo-500/10 rounded-full blur-2xl group-hover:bg-indigo-500/20 transition-all"></div>
					<div class="flex items-center justify-between text-zinc-400 text-xs font-medium mb-2">
						<span>Tổng ngân sách giới hạn</span>
						<span class="w-7 h-7 rounded-lg bg-indigo-500/10 text-indigo-400 flex items-center justify-center">
							<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
								<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 12l2 2 4-4m5.618-4.016A11.955 11.955 0 0112 2.944a11.955 11.955 0 01-8.618 3.04A12.02 12.02 0 003 9c0 5.591 3.824 10.29 9 11.622 5.176-1.332 9-6.03 9-11.622 0-1.042-.133-2.052-.382-3.016z" />
							</svg>
						</span>
					</div>
					<div class="text-2xl font-black text-indigo-300 tracking-tight">
						{formatVND(overview?.totalBudget || 0)}
					</div>
					<div class="mt-2 text-[11px] text-zinc-500">
						Tổng hạn mức của {categories.length} danh mục
					</div>
				</div>

				<!-- Remaining Budget Card -->
				<div class="p-5 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl relative overflow-hidden group">
					<div class="absolute -right-4 -bottom-4 w-24 h-24 bg-emerald-500/10 rounded-full blur-2xl group-hover:bg-emerald-500/20 transition-all"></div>
					<div class="flex items-center justify-between text-zinc-400 text-xs font-medium mb-2">
						<span>Ngân sách còn lại</span>
						<span class="w-7 h-7 rounded-lg bg-emerald-500/10 text-emerald-400 flex items-center justify-center">
							<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
								<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8c-1.657 0-3 .895-3 2s1.343 2 3 2 3 .895 3 2-1.343 2-3 2m0-8c1.11 0 2.08.402 2.599 1M12 8V7m0 1v8m0 0v1m0-1c-1.11 0-2.08-.402-2.599-1" />
							</svg>
						</span>
					</div>
					<div class="text-2xl font-black text-emerald-400 tracking-tight">
						{formatVND(overview?.remainingBudget || 0)}
					</div>
					<div class="mt-2 text-[11px] text-zinc-500">
						{(overview?.totalSpent || 0) > (overview?.totalBudget || 0) ? '⚠️ Đã vượt quá ngân sách' : '✓ Chi tiêu trong tầm kiểm soát'}
					</div>
				</div>

				<!-- Total Income Card -->
				<div class="p-5 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl relative overflow-hidden group">
					<div class="absolute -right-4 -bottom-4 w-24 h-24 bg-cyan-500/10 rounded-full blur-2xl group-hover:bg-cyan-500/20 transition-all"></div>
					<div class="flex items-center justify-between text-zinc-400 text-xs font-medium mb-2">
						<span>Tổng tiền nhận vào</span>
						<span class="w-7 h-7 rounded-lg bg-cyan-500/10 text-cyan-400 flex items-center justify-center">
							<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
								<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M5 10l7-7m0 0l7 7m-7-7v18" />
							</svg>
						</span>
					</div>
					<div class="text-2xl font-black text-cyan-400 tracking-tight">
						{formatVND(overview?.totalIncome || 0)}
					</div>
					<div class="mt-2 text-[11px] text-zinc-500">
						{transactions.filter(t => t.type === 'INCOME').length} khoản thu nhận về
					</div>
				</div>
			</div>

			<!-- CATEGORY BUDGETS LIST & LIMIT ADJUSTMENT -->
			<div class="p-6 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl space-y-5">
				<div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3 border-b border-zinc-800/60 pb-4">
					<div>
						<h2 class="text-base font-bold text-zinc-100 flex items-center gap-2">
							Tiến độ chi tiêu & Hạn mức từng mục
							<span class="text-xs font-normal text-zinc-400">({overview?.categories?.length || 0} mục)</span>
						</h2>
						<p class="text-xs text-zinc-400 mt-0.5">Bạn có thể chỉnh sửa số tiền giới hạn cho từng mục bất kỳ lúc nào.</p>
					</div>

					<div class="flex items-center gap-2">
						<button
							onclick={openAddCategoryModal}
							class="flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-xs font-medium bg-zinc-800 hover:bg-zinc-700 text-zinc-200 border border-zinc-700/60 transition"
						>
							<svg xmlns="http://www.w3.org/2000/svg" class="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
								<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 4v16m8-8H4" />
							</svg>
							<span>Thêm mục mới</span>
						</button>
					</div>
				</div>

				<!-- Categories grid -->
				<div class="grid grid-cols-1 md:grid-cols-2 gap-4">
					{#each overview?.categories || [] as cat (cat.categoryId)}
						{@const isOverLimit = cat.spent > cat.budgetLimit}
						{@const isNearLimit = !isOverLimit && cat.percentage >= 80}
						<div class="p-4 rounded-xl bg-zinc-950/60 border border-zinc-800/70 hover:border-zinc-700 transition relative group">
							<div class="flex items-start justify-between gap-3 mb-3">
								<div class="flex items-center gap-3">
									<div
										class="w-10 h-10 rounded-xl flex items-center justify-center text-white shadow-md"
										style="background-color: {cat.color || '#6366f1'}33; border: 1px solid {cat.color || '#6366f1'}66;"
									>
										<span class="text-sm font-bold" style="color: {cat.color || '#6366f1'}">
											{cat.name.slice(0, 1).toUpperCase()}
										</span>
									</div>
									<div>
										<h3 class="text-sm font-semibold text-zinc-100 flex items-center gap-2">
											{cat.name}
											{#if isOverLimit}
												<span class="text-[10px] px-1.5 py-0.5 rounded bg-rose-500/20 text-rose-400 border border-rose-500/30 font-medium">Vượt hạn mức</span>
											{:else if isNearLimit}
												<span class="text-[10px] px-1.5 py-0.5 rounded bg-amber-500/20 text-amber-400 border border-amber-500/30 font-medium">Sắp chạm trần</span>
											{/if}
										</h3>
										<p class="text-[11px] text-zinc-500">{cat.transactionCount} giao dịch trong tháng</p>
									</div>
								</div>

								<div class="flex items-center gap-1">
									<!-- Edit Full Category (Name, Color, Limit) -->
									<button
										onclick={() => openEditCategoryModal(cat)}
										class="flex items-center gap-1 px-2 py-1 rounded-lg text-xs font-medium text-zinc-400 hover:text-indigo-300 hover:bg-indigo-500/10 border border-transparent hover:border-indigo-500/20 transition"
										title="Sửa tên danh mục, màu sắc, hạn mức"
									>
										<svg xmlns="http://www.w3.org/2000/svg" class="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
											<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M11 5H6a2 2 0 00-2 2v11a2 2 0 002 2h11a2 2 0 002-2v-5m-1.414-9.414a2 2 0 112.828 2.828L11.828 15H9v-2.828l8.586-8.586z" />
										</svg>
										<span>Sửa mục</span>
									</button>

									<!-- Quick Edit Budget Button -->
									<button
										onclick={() => openEditBudgetModal(cat)}
										class="flex items-center gap-1 px-2 py-1 rounded-lg text-xs font-medium text-zinc-400 hover:text-emerald-300 hover:bg-emerald-500/10 border border-transparent hover:border-emerald-500/20 transition"
										title="Chỉnh sửa nhanh hạn mức mục này"
									>
										<svg xmlns="http://www.w3.org/2000/svg" class="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
											<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8c-1.657 0-3 .895-3 2s1.343 2 3 2 3 .895 3 2-1.343 2-3 2m0-8c1.11 0 2.08.402 2.599 1M12 8V7m0 1v8m0 0v1m0-1c-1.11 0-2.08-.402-2.599-1" />
										</svg>
										<span>Hạn mức</span>
									</button>
								</div>
							</div>

							<!-- Amount info -->
							<div class="flex items-baseline justify-between text-xs mb-2">
								<div class="flex items-baseline gap-1.5">
									<span class="font-bold text-sm {isOverLimit ? 'text-rose-400' : 'text-zinc-100'}">
										{formatVND(cat.spent)}
									</span>
									<span class="text-zinc-500 text-[11px]">/ {formatVND(cat.budgetLimit)}</span>
								</div>
								<span class="font-semibold text-xs {isOverLimit ? 'text-rose-400' : isNearLimit ? 'text-amber-400' : 'text-zinc-400'}">
									{cat.percentage.toFixed(1)}%
								</span>
							</div>

							<!-- Progress Bar -->
							<div class="w-full h-2 rounded-full bg-zinc-800/80 overflow-hidden">
								<div
									class="h-full rounded-full transition-all duration-500 {isOverLimit ? 'bg-rose-500' : isNearLimit ? 'bg-amber-500' : 'bg-gradient-to-r from-emerald-500 to-indigo-500'}"
									style="width: {Math.min(100, cat.percentage)}%;"
								></div>
							</div>

							<!-- Remaining footer -->
							<div class="mt-2 flex items-center justify-between text-[11px] text-zinc-500">
								<span>
									{#if isOverLimit}
										Đã vượt <strong class="text-rose-400 font-semibold">{formatVND(cat.spent - cat.budgetLimit)}</strong>
									{:else}
										Còn lại <strong class="text-emerald-400 font-semibold">{formatVND(cat.remaining)}</strong>
									{/if}
								</span>
								<button
									onclick={() => {
										transactionCategoryFilter = cat.categoryId;
										activeSubTab = 'transactions';
									}}
									class="text-indigo-400 hover:underline"
								>
									Xem lịch sử →
								</button>
							</div>
						</div>
					{/each}
				</div>
			</div>

			<!-- DAILY SPENDING CHART -->
			<div class="p-6 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl space-y-4">
				<div class="flex items-center justify-between">
					<div>
						<h2 class="text-base font-bold text-zinc-100">Biểu đồ chi tiêu theo ngày ({selectedMonth})</h2>
						<p class="text-xs text-zinc-400">Xem diễn biến chi tiêu hàng ngày trong tháng</p>
					</div>
				</div>

				<!-- Daily Bar chart -->
				{#if dailyEntries.length === 0}
					<div class="text-center py-12 text-zinc-500 text-xs">
						Chưa có dữ liệu chi tiêu nào trong tháng {selectedMonth}.
					</div>
				{:else}
					<div class="pt-6 pb-2 overflow-x-auto">
						<div class="flex items-end gap-2 h-44 min-w-[600px] border-b border-zinc-800 pb-2 px-2">
							{#each dailyEntries as [dateStr, amount]}
								{@const dayNum = dateStr.slice(-2)}
								{@const heightPercent = Math.max(8, (amount / maxDaily) * 100)}
								<div class="flex-1 flex flex-col items-center group relative cursor-pointer" onclick={() => handleDayClick(dateStr)}>
									<!-- Tooltip on hover -->
									<div class="absolute -top-10 opacity-0 group-hover:opacity-100 transition pointer-events-none bg-zinc-950 px-2 py-1 rounded text-[10px] text-zinc-200 border border-zinc-800 shadow-xl whitespace-nowrap z-20">
										<p class="font-bold text-emerald-400">{formatVND(amount)}</p>
										<p class="text-zinc-500">{dateStr}</p>
									</div>

									<!-- Bar -->
									<div
										class="w-full max-w-[20px] rounded-t-md transition-all duration-300 group-hover:brightness-125 bg-gradient-to-t from-indigo-600/80 to-emerald-500"
										style="height: {heightPercent}%;"
									></div>
									<span class="text-[10px] text-zinc-500 mt-1">{dayNum}</span>
								</div>
							{/each}
						</div>
					</div>
				{/if}
			</div>
		</div>
	{/if}

	<!-- TAB 2: EXPENSE CALENDAR -->
	{#if activeSubTab === 'calendar'}
		<div class="p-6 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl space-y-6">
			<div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3 border-b border-zinc-800/60 pb-4">
				<div>
					<h2 class="text-base font-bold text-zinc-100 flex items-center gap-2">
						Lịch Thống Kê Chi Tiêu
						<span class="text-xs font-normal text-indigo-400">({selectedMonth})</span>
					</h2>
					<p class="text-xs text-zinc-400 mt-0.5">Nhấp vào bất kỳ ngày nào để xem chi tiết hoặc thêm khoản chi nhanh.</p>
				</div>

				<div class="flex items-center gap-3 text-xs text-zinc-400">
					<div class="flex items-center gap-1.5">
						<span class="w-2.5 h-2.5 rounded-full bg-rose-500"></span>
						<span>Có phát sinh chi tiêu</span>
					</div>
					<div class="flex items-center gap-1.5">
						<span class="w-2.5 h-2.5 rounded-full bg-zinc-700"></span>
						<span>Không có chi tiêu</span>
					</div>
				</div>
			</div>

			<!-- CALENDAR GRID -->
			<div>
				<!-- Days of week headers -->
				<div class="grid grid-cols-7 gap-2 mb-2 text-center text-xs font-semibold text-zinc-400">
					<div class="py-1">Thứ 2</div>
					<div class="py-1">Thứ 3</div>
					<div class="py-1">Thứ 4</div>
					<div class="py-1">Thứ 5</div>
					<div class="py-1">Thứ 6</div>
					<div class="py-1 text-indigo-400">Thứ 7</div>
					<div class="py-1 text-rose-400">Chủ Nhật</div>
				</div>

				<!-- Days grid -->
				<div class="grid grid-cols-7 gap-2">
					{#each calendarMonthData as day}
						{@const isToday = day.dateStr === new Date().toISOString().slice(0, 10)}
						<button
							onclick={() => handleDayClick(day.dateStr)}
							class="min-h-[90px] p-2 rounded-xl text-left transition-all border flex flex-col justify-between {day.isCurrentMonth ? 'bg-zinc-950/60 hover:bg-zinc-900 border-zinc-800/80 hover:border-indigo-500/50' : 'bg-zinc-950/20 text-zinc-600 border-zinc-900 opacity-40'} {isToday ? 'ring-2 ring-indigo-500/70' : ''}"
						>
							<div class="flex items-center justify-between w-full">
								<span class="text-xs font-bold {isToday ? 'text-indigo-400 bg-indigo-500/20 px-1.5 py-0.5 rounded-full' : 'text-zinc-300'}">
									{day.dayNumber}
								</span>
								{#if isToday}
									<span class="text-[9px] text-indigo-400 font-medium">Hôm nay</span>
								{/if}
							</div>

							<div class="mt-2">
								{#if day.spent > 0}
									<div class="px-2 py-1 rounded-lg bg-rose-500/10 border border-rose-500/20 text-right">
										<span class="block text-[11px] font-bold text-rose-400">
											-{formatCompactVND(day.spent)}
										</span>
									</div>
								{:else if day.isCurrentMonth}
									<div class="text-[10px] text-zinc-600 text-right pr-1">-</div>
								{/if}
							</div>
						</button>
					{/each}
				</div>
			</div>
		</div>
	{/if}

	<!-- TAB 3: TRANSACTIONS LIST -->
	{#if activeSubTab === 'transactions'}
		<div class="p-6 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl space-y-5">
			<!-- FILTERS & SEARCH -->
			<div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3 border-b border-zinc-800/60 pb-4">
				<div class="flex flex-wrap items-center gap-2 flex-1">
					<!-- Search input -->
					<div class="relative flex-1 min-w-[200px] max-w-sm">
						<input
							type="text"
							bind:value={transactionSearch}
							placeholder="Tìm theo nội dung, tài khoản..."
							class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2 pl-9 text-xs text-zinc-200 outline-none focus:border-indigo-500 transition"
						/>
						<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4 text-zinc-500 absolute left-3 top-2.5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
							<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M21 21l-6-6m2-5a7 7 0 11-14 0 7 7 0 0114 0z" />
						</svg>
					</div>

					<!-- Category filter -->
					<select
						bind:value={transactionCategoryFilter}
						class="bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-xs text-zinc-200 outline-none focus:border-indigo-500 transition cursor-pointer"
					>
						<option value="all">Tất cả danh mục</option>
						{#each categories as cat}
							<option value={cat.id}>{cat.name}</option>
						{/each}
					</select>

					<!-- Type filter -->
					<select
						bind:value={transactionTypeFilter}
						class="bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-xs text-zinc-200 outline-none focus:border-indigo-500 transition cursor-pointer"
					>
						<option value="all">Tất cả loại</option>
						<option value="EXPENSE">Chi tiêu (-)</option>
						<option value="INCOME">Tiền vào (+)</option>
					</select>
				</div>

				<div class="text-xs text-zinc-400">
					Hiển thị <strong>{filteredTransactions.length}</strong> giao dịch
				</div>
			</div>

			<!-- TRANSACTIONS TABLE -->
			{#if filteredTransactions.length === 0}
				<div class="text-center py-16 text-zinc-500 text-xs">
					Không tìm thấy giao dịch nào phù hợp trong tháng {selectedMonth}.
				</div>
			{:else}
				<div class="overflow-x-auto">
					<table class="w-full text-left text-xs">
						<thead>
							<tr class="text-zinc-500 border-b border-zinc-800/80">
								<th class="py-3 px-3 font-semibold">Thời gian</th>
								<th class="py-3 px-3 font-semibold">Danh mục</th>
								<th class="py-3 px-3 font-semibold">Nội dung</th>
								<th class="py-3 px-3 font-semibold">Nguồn</th>
								<th class="py-3 px-3 font-semibold text-right">Số tiền</th>
								<th class="py-3 px-3 font-semibold text-right">Thao tác</th>
							</tr>
						</thead>
						<tbody class="divide-y divide-zinc-800/40">
							{#each filteredTransactions as tx (tx.id)}
								<tr class="hover:bg-zinc-800/30 transition group">
									<td class="py-3 px-3 text-zinc-400 whitespace-nowrap">
										{tx.date || '—'}
									</td>
									<td class="py-3 px-3 whitespace-nowrap">
										<span class="inline-flex items-center px-2 py-0.5 rounded-full text-[11px] font-medium bg-zinc-800 text-zinc-300 border border-zinc-700/50">
											{tx.categoryName || 'Khác'}
										</span>
									</td>
									<td class="py-3 px-3 text-zinc-200 max-w-xs truncate">
										{tx.description}
										{#if tx.accountNumber}
											<span class="block text-[10px] text-zinc-500">TK: {tx.accountNumber}</span>
										{/if}
									</td>
									<td class="py-3 px-3 whitespace-nowrap">
										{#if tx.source === 'MBBANK_EMAIL'}
											<span class="inline-flex items-center gap-1 px-2 py-0.5 rounded text-[10px] font-medium bg-blue-500/10 text-blue-400 border border-blue-500/20">
												<span class="w-1.5 h-1.5 rounded-full bg-blue-400"></span>
												MB Bank Email
											</span>
										{:else}
											<span class="inline-flex items-center px-2 py-0.5 rounded text-[10px] font-medium bg-zinc-800 text-zinc-400">
												Thủ công
											</span>
										{/if}
									</td>
									<td class="py-3 px-3 text-right font-bold whitespace-nowrap {tx.type === 'INCOME' ? 'text-emerald-400' : 'text-rose-400'}">
										{tx.type === 'INCOME' ? '+' : '-'}{formatVND(tx.amount)}
									</td>
									<td class="py-3 px-3 text-right whitespace-nowrap">
										<div class="flex items-center justify-end gap-1 opacity-80 group-hover:opacity-100">
											<button
												onclick={() => openEditTransactionModal(tx)}
												class="p-1.5 rounded-lg text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800 transition"
												title="Sửa"
											>
												<svg xmlns="http://www.w3.org/2000/svg" class="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
													<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M15.232 5.232l3.536 3.536m-2.036-5.036a2.5 2.5 0 113.536 3.536L6.5 21.036H3v-3.572L16.732 3.732z" />
												</svg>
											</button>
											<button
												onclick={() => confirmDeleteTransaction(tx)}
												class="p-1.5 rounded-lg text-rose-400 hover:text-rose-300 hover:bg-rose-500/10 transition"
												title="Xóa"
											>
												<svg xmlns="http://www.w3.org/2000/svg" class="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
													<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 7l-.867 12.142A2 2 0 0116.138 21H7.862a2 2 0 01-1.995-1.858L5 7m5 4v6m4-6v6m1-10V4a1 1 0 00-1-1h-4a1 1 0 00-1 1v3M4 7h16" />
												</svg>
											</button>
										</div>
									</td>
								</tr>
							{/each}
						</tbody>
					</table>
				</div>
			{/if}
		</div>
	{/if}

	<!-- TAB 4: MB BANK EMAIL CONFIGURATION -->
	{#if activeSubTab === 'settings'}
		<div class="max-w-3xl mx-auto p-6 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl space-y-6">
			<div class="border-b border-zinc-800/60 pb-4">
				<h2 class="text-base font-bold text-zinc-100 flex items-center gap-2">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-5 h-5 text-blue-400" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M3 8l7.89 5.26a2 2 0 002.22 0L21 8M5 19h14a2 2 0 002-2V7a2 2 0 00-2-2H5a2 2 0 00-2 2v10a2 2 0 002 2z" />
					</svg>
					Cấu Hình Đọc Email Tự Động Từ MB Bank
				</h2>
				<p class="text-xs text-zinc-400 mt-1">
					Sentinel sẽ kết nối tới hòm thư của bạn qua giao thức bảo mật IMAP SSL để đọc các email thông báo biến động số dư do MB Bank gửi về và tự động thêm vào danh sách chi tiêu.
				</p>
			</div>

			<!-- Current status card -->
			<div class="p-4 rounded-xl bg-zinc-950/70 border border-zinc-800/80 flex flex-wrap items-center justify-between gap-4">
				<div>
					<span class="text-xs text-zinc-400">Trạng thái đồng bộ gần nhất:</span>
					<div class="flex items-center gap-2 mt-1">
						{#if settings.lastSyncStatus === 'SUCCESS'}
							<span class="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-xs font-semibold bg-emerald-500/10 text-emerald-400 border border-emerald-500/20">
								<span class="w-1.5 h-1.5 rounded-full bg-emerald-400"></span> Thành công
							</span>
						{:else if settings.lastSyncStatus === 'ERROR'}
							<span class="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-xs font-semibold bg-rose-500/10 text-rose-400 border border-rose-500/20">
								<span class="w-1.5 h-1.5 rounded-full bg-rose-400"></span> Thất bại ({settings.lastSyncError})
							</span>
						{:else}
							<span class="text-xs text-zinc-500">Chưa đồng bộ</span>
						{/if}
						{#if settings.lastSyncTime}
							<span class="text-xs text-zinc-500">• {settings.lastSyncTime}</span>
						{/if}
					</div>
				</div>

				<div class="text-right">
					<span class="text-xs text-zinc-400">Tổng giao dịch từ email:</span>
					<div class="text-lg font-bold text-indigo-400">{settings.totalSyncedCount || 0} giao dịch</div>
				</div>
			</div>

			<!-- Settings Form -->
			<div class="grid grid-cols-1 md:grid-cols-2 gap-4">
				<!-- Email address -->
				<div class="space-y-1.5">
					<label class="block text-xs font-medium text-zinc-300">
						Địa chỉ Email nhận thư MB Bank <span class="text-rose-400">*</span>
					</label>
					<input
						type="email"
						bind:value={settings.emailAccount}
						placeholder="vd: yourname@gmail.com"
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2.5 text-xs text-zinc-200 outline-none focus:border-indigo-500 transition"
					/>
					<p class="text-[10px] text-zinc-500">Email mà MB Bank gửi thông báo biến động số dư về.</p>
				</div>

				<!-- App Password -->
				<div class="space-y-1.5">
					<label class="block text-xs font-medium text-zinc-300">
						Mật khẩu ứng dụng (App Password) <span class="text-rose-400">*</span>
					</label>
					<input
						type="password"
						bind:value={settings.emailPassword}
						placeholder="Nhập 16 ký tự App Password"
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2.5 text-xs text-zinc-200 outline-none focus:border-indigo-500 transition"
					/>
					<p class="text-[10px] text-zinc-500">
						Với Gmail: Tạo mật khẩu ứng dụng tại <a href="https://myaccount.google.com/apppasswords" target="_blank" class="text-indigo-400 hover:underline">Google App Passwords</a>.
					</p>
				</div>

				<!-- IMAP Host -->
				<div class="space-y-1.5">
					<label class="block text-xs font-medium text-zinc-300">Máy chủ IMAP</label>
					<input
						type="text"
						bind:value={settings.imapHost}
						placeholder="imap.gmail.com"
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2.5 text-xs text-zinc-200 outline-none focus:border-indigo-500 transition"
					/>
				</div>

				<!-- IMAP Port -->
				<div class="space-y-1.5">
					<label class="block text-xs font-medium text-zinc-300">Cổng IMAP (SSL)</label>
					<input
						type="number"
						bind:value={settings.imapPort}
						placeholder="993"
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2.5 text-xs text-zinc-200 outline-none focus:border-indigo-500 transition"
					/>
				</div>

				<!-- Sender Filter -->
				<div class="space-y-1.5">
					<label class="block text-xs font-medium text-zinc-300">Lọc địa chỉ người gửi</label>
					<input
						type="text"
						bind:value={settings.senderFilter}
						placeholder="mbbank.com.vn"
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2.5 text-xs text-zinc-200 outline-none focus:border-indigo-500 transition"
					/>
					<p class="text-[10px] text-zinc-500">Chỉ xử lý các email có người gửi chứa từ khóa này.</p>
				</div>

				<!-- Sync interval -->
				<div class="space-y-1.5">
					<label class="block text-xs font-medium text-zinc-300">Chu kỳ tự động quét (Phút)</label>
					<input
						type="number"
						bind:value={settings.syncIntervalMinutes}
						min="5"
						max="1440"
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2.5 text-xs text-zinc-200 outline-none focus:border-indigo-500 transition"
					/>
				</div>
			</div>

			<!-- Auto sync toggle -->
			<div class="flex items-center justify-between p-4 rounded-xl bg-zinc-950/50 border border-zinc-800/80">
				<div>
					<span class="text-xs font-semibold text-zinc-200">Tự động quét email định kỳ trong nền</span>
					<p class="text-[11px] text-zinc-500">Sentinel sẽ tự động quét hòm thư định kỳ mà không cần bấm thủ công.</p>
				</div>
				<label class="relative inline-flex items-center cursor-pointer">
					<input type="checkbox" bind:checked={settings.autoSyncEnabled} class="sr-only peer" />
					<div class="w-11 h-6 bg-zinc-800 peer-focus:outline-none rounded-full peer peer-checked:after:translate-x-full peer-checked:after:border-white after:content-[''] after:absolute after:top-[2px] after:left-[2px] after:bg-white after:border-zinc-300 after:border after:rounded-full after:h-5 after:w-5 after:transition-all peer-checked:bg-indigo-600"></div>
				</label>
			</div>

			<!-- Buttons -->
			<div class="flex items-center justify-end gap-3 pt-3 border-t border-zinc-800/60">
				<button
					onclick={testEmailConnection}
					disabled={isTestingConnection}
					class="px-4 py-2 rounded-xl text-xs font-medium bg-zinc-800 hover:bg-zinc-700 text-zinc-200 border border-zinc-700/60 transition disabled:opacity-50 flex items-center gap-2"
				>
					<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4 {isTestingConnection ? 'animate-spin' : ''}" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M13 10V3L4 14h7v7l9-11h-7z" />
					</svg>
					<span>{isTestingConnection ? 'Đang kiểm tra...' : 'Kiểm tra kết nối'}</span>
				</button>

				<button
					onclick={saveEmailSettings}
					class="px-5 py-2 rounded-xl text-xs font-semibold bg-indigo-600 hover:bg-indigo-500 text-white shadow-lg shadow-indigo-950/40 border border-indigo-400/30 transition"
				>
					Lưu cấu hình
				</button>
			</div>
		</div>
	{/if}
</div>

<!-- MODAL: ADD / EDIT TRANSACTION -->
{#if showTransactionModal}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-in fade-in duration-200">
		<div class="w-full max-w-md bg-zinc-900 border border-zinc-800 rounded-2xl shadow-2xl p-6 space-y-4">
			<div class="flex items-center justify-between border-b border-zinc-800 pb-3">
				<h3 class="text-base font-bold text-zinc-100">
					{isEditingTx ? 'Sửa Khoản Chi Tiêu' : 'Thêm Khoản Chi Tiêu Mới'}
				</h3>
				<button onclick={() => (showTransactionModal = false)} class="p-1 rounded-lg text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-5 h-5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M6 18L18 6M6 6l12 12" />
					</svg>
				</button>
			</div>

			<div class="space-y-3.5 text-xs">
				<!-- Type (Expense / Income) -->
				<div>
					<label class="block text-zinc-400 mb-1 font-medium">Loại giao dịch</label>
					<div class="grid grid-cols-2 gap-2">
						<button
							type="button"
							onclick={() => (txForm.type = 'EXPENSE')}
							class="py-2 rounded-xl font-semibold border transition {txForm.type === 'EXPENSE' ? 'bg-rose-500/20 text-rose-400 border-rose-500/50' : 'bg-zinc-950 text-zinc-400 border-zinc-800'}"
						>
							- Chi Tiêu
						</button>
						<button
							type="button"
							onclick={() => (txForm.type = 'INCOME')}
							class="py-2 rounded-xl font-semibold border transition {txForm.type === 'INCOME' ? 'bg-emerald-500/20 text-emerald-400 border-emerald-500/50' : 'bg-zinc-950 text-zinc-400 border-zinc-800'}"
						>
							+ Thu Nhập
						</button>
					</div>
				</div>

				<!-- Amount -->
				<div>
					<label class="block text-zinc-400 mb-1 font-medium">Số tiền (VNĐ) <span class="text-rose-400">*</span></label>
					<input
						type="number"
						bind:value={txForm.amount}
						min="0"
						step="1000"
						placeholder="50000"
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2.5 text-sm font-bold text-zinc-100 outline-none focus:border-indigo-500"
					/>
					<p class="text-[11px] text-zinc-500 mt-1">{formatVND(txForm.amount)}</p>
				</div>

				<!-- Category -->
				<div>
					<label class="block text-zinc-400 mb-1 font-medium">Danh mục mục tiêu</label>
					<select
						bind:value={txForm.categoryId}
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2.5 text-xs text-zinc-100 outline-none focus:border-indigo-500 cursor-pointer"
					>
						{#each categories as cat}
							<option value={cat.id}>{cat.name} (Hạn mức: {formatCompactVND(cat.budgetLimit)})</option>
						{/each}
					</select>
				</div>

				<!-- Date and Time -->
				<div class="grid grid-cols-2 gap-2">
					<div>
						<label class="block text-zinc-400 mb-1 font-medium">Ngày</label>
						<input
							type="date"
							bind:value={txForm.date}
							class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-xs text-zinc-100 outline-none focus:border-indigo-500"
						/>
					</div>
					<div>
						<label class="block text-zinc-400 mb-1 font-medium">Giờ</label>
						<input
							type="time"
							bind:value={txForm.time}
							class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-xs text-zinc-100 outline-none focus:border-indigo-500"
						/>
					</div>
				</div>

				<!-- Description -->
				<div>
					<label class="block text-zinc-400 mb-1 font-medium">Nội dung ghi chú <span class="text-rose-400">*</span></label>
					<input
						type="text"
						bind:value={txForm.description}
						placeholder="vd: Cơm trưa highlands, mua đồ shopee..."
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2 text-xs text-zinc-100 outline-none focus:border-indigo-500"
					/>
				</div>
			</div>

			<div class="flex items-center justify-end gap-2 pt-3 border-t border-zinc-800">
				<button
					type="button"
					onclick={() => (showTransactionModal = false)}
					class="px-4 py-2 rounded-xl text-xs font-medium text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800"
				>
					Hủy
				</button>
				<button
					type="button"
					onclick={saveTransaction}
					class="px-5 py-2 rounded-xl text-xs font-semibold bg-emerald-600 hover:bg-emerald-500 text-white shadow-lg shadow-emerald-950/40"
				>
					{isEditingTx ? 'Lưu thay đổi' : 'Thêm giao dịch'}
				</button>
			</div>
		</div>
	</div>
{/if}

<!-- MODAL: EDIT CATEGORY BUDGET LIMIT -->
{#if showBudgetModal && editingCategory}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-in fade-in duration-200">
		<div class="w-full max-w-sm bg-zinc-900 border border-zinc-800 rounded-2xl shadow-2xl p-6 space-y-4">
			<div class="flex items-center justify-between border-b border-zinc-800 pb-3">
				<h3 class="text-base font-bold text-zinc-100 flex items-center gap-2">
					<span>Chỉnh Sửa Hạn Mức</span>
				</h3>
				<button onclick={() => (showBudgetModal = false)} class="p-1 rounded-lg text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-5 h-5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M6 18L18 6M6 6l12 12" />
					</svg>
				</button>
			</div>

			<div class="space-y-3 text-xs">
				<p class="text-zinc-400">
					Đặt số tiền giới hạn tối đa bạn muốn chi tiêu cho mục <strong class="text-indigo-400">{editingCategory.name}</strong> trong một tháng:
				</p>

				<div>
					<label class="block text-zinc-400 mb-1 font-medium">Số tiền giới hạn (VNĐ)</label>
					<input
						type="number"
						bind:value={budgetEditLimit}
						min="0"
						step="50000"
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2.5 text-base font-bold text-indigo-400 outline-none focus:border-indigo-500"
					/>
					<p class="text-[11px] text-zinc-500 mt-1">{formatVND(budgetEditLimit)}</p>
				</div>
			</div>

			<div class="flex items-center justify-end gap-2 pt-3 border-t border-zinc-800">
				<button
					type="button"
					onclick={() => (showBudgetModal = false)}
					class="px-4 py-2 rounded-xl text-xs font-medium text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800"
				>
					Hủy
				</button>
				<button
					type="button"
					onclick={saveBudgetLimit}
					class="px-5 py-2 rounded-xl text-xs font-semibold bg-indigo-600 hover:bg-indigo-500 text-white shadow-lg shadow-indigo-950/40"
				>
					Lưu hạn mức
				</button>
			</div>
		</div>
	</div>
{/if}

<!-- MODAL: ADD / EDIT FULL CATEGORY -->
{#if showCategoryManageModal}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-in fade-in duration-200">
		<div class="w-full max-w-sm bg-zinc-900 border border-zinc-800 rounded-2xl shadow-2xl p-6 space-y-4">
			<div class="flex items-center justify-between border-b border-zinc-800 pb-3">
				<h3 class="text-base font-bold text-zinc-100">
					{isEditingCategoryItem ? 'Sửa Danh Mục' : 'Thêm Danh Mục Chi Tiêu Mới'}
				</h3>
				<button onclick={() => (showCategoryManageModal = false)} class="p-1 rounded-lg text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-5 h-5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M6 18L18 6M6 6l12 12" />
					</svg>
				</button>
			</div>

			<div class="space-y-3.5 text-xs">
				<div>
					<label class="block text-zinc-400 mb-1 font-medium">Tên danh mục <span class="text-rose-400">*</span></label>
					<input
						type="text"
						bind:value={categoryForm.name}
						placeholder="vd: Du lịch, Thú cưng, Học tập..."
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2 text-xs text-zinc-100 outline-none focus:border-indigo-500"
					/>
				</div>

				<div>
					<label class="block text-zinc-400 mb-1 font-medium">Số tiền giới hạn hàng tháng (VNĐ)</label>
					<input
						type="number"
						bind:value={categoryForm.budgetLimit}
						min="0"
						step="50000"
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2 text-xs text-zinc-100 outline-none focus:border-indigo-500"
					/>
					<p class="text-[11px] text-zinc-500 mt-1">{formatVND(categoryForm.budgetLimit)}</p>
				</div>

				<div>
					<label class="block text-zinc-400 mb-1 font-medium">Màu sắc nhận diện</label>
					<div class="flex items-center gap-2">
						<input
							type="color"
							bind:value={categoryForm.color}
							class="w-8 h-8 rounded-lg border border-zinc-800 cursor-pointer bg-transparent"
						/>
						<span class="text-zinc-400 font-mono text-xs">{categoryForm.color}</span>
					</div>
				</div>
			</div>

			<div class="flex items-center justify-between pt-3 border-t border-zinc-800">
				<div>
					{#if isEditingCategoryItem && categoryForm.id}
						<button
							type="button"
							onclick={() => {
								if (categoryForm.id) {
									showCategoryManageModal = false;
									deleteCategory(categoryForm.id);
								}
							}}
							class="px-3 py-1.5 rounded-xl text-xs font-medium text-rose-400 hover:text-rose-300 hover:bg-rose-500/10 border border-rose-500/20 transition"
						>
							Xóa mục
						</button>
					{/if}
				</div>

				<div class="flex items-center gap-2">
					<button
						type="button"
						onclick={() => (showCategoryManageModal = false)}
						class="px-4 py-2 rounded-xl text-xs font-medium text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800"
					>
						Hủy
					</button>
					<button
						type="button"
						onclick={saveCategoryItem}
						class="px-5 py-2 rounded-xl text-xs font-semibold bg-indigo-600 hover:bg-indigo-500 text-white shadow-lg shadow-indigo-950/40"
					>
						{isEditingCategoryItem ? 'Lưu thay đổi' : 'Tạo danh mục'}
					</button>
				</div>
			</div>
		</div>
	</div>
{/if}

<!-- MODAL: CALENDAR DAY DETAIL & FAST ADD -->
{#if showDayDetailModal && calendarSelectedDate}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-in fade-in duration-200">
		<div class="w-full max-w-lg bg-zinc-900 border border-zinc-800 rounded-2xl shadow-2xl p-6 space-y-4">
			<div class="flex items-center justify-between border-b border-zinc-800 pb-3">
				<div>
					<h3 class="text-base font-bold text-zinc-100 flex items-center gap-2">
						<span>Chi tiết ngày {calendarSelectedDate}</span>
					</h3>
					<p class="text-xs text-zinc-400">
						Tổng chi: <strong class="text-rose-400">{formatVND(overview?.dailySpending?.[calendarSelectedDate] || 0)}</strong>
					</p>
				</div>
				<button onclick={() => (showDayDetailModal = false)} class="p-1 rounded-lg text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-5 h-5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M6 18L18 6M6 6l12 12" />
					</svg>
				</button>
			</div>

			<!-- Day transactions list -->
			<div class="max-h-64 overflow-y-auto space-y-2 text-xs">
				{#if dayTransactions.length === 0}
					<div class="text-center py-8 text-zinc-500">
						Không có khoản chi nào trong ngày này.
					</div>
				{:else}
					{#each dayTransactions as tx}
						<div class="flex items-center justify-between p-3 rounded-xl bg-zinc-950/70 border border-zinc-800/80">
							<div>
								<div class="font-medium text-zinc-200 flex items-center gap-2">
									<span>{tx.description}</span>
									<span class="text-[10px] px-1.5 py-0.5 rounded bg-zinc-800 text-zinc-400">
										{tx.categoryName}
									</span>
								</div>
								<span class="text-[11px] text-zinc-500">{tx.date}</span>
							</div>

							<div class="flex items-center gap-3">
								<span class="font-bold {tx.type === 'INCOME' ? 'text-emerald-400' : 'text-rose-400'}">
									{tx.type === 'INCOME' ? '+' : '-'}{formatVND(tx.amount)}
								</span>
								<button
									onclick={() => {
										showDayDetailModal = false;
										openEditTransactionModal(tx);
									}}
									class="text-zinc-400 hover:text-zinc-200"
								>
									Sửa
								</button>
							</div>
						</div>
					{/each}
				{/if}
			</div>

			<div class="flex items-center justify-between pt-3 border-t border-zinc-800">
				<button
					type="button"
					onclick={() => {
						showDayDetailModal = false;
						openCreateTransactionModal(calendarSelectedDate);
					}}
					class="px-4 py-2 rounded-xl text-xs font-semibold bg-emerald-600 hover:bg-emerald-500 text-white flex items-center gap-1.5"
				>
					<svg xmlns="http://www.w3.org/2000/svg" class="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 4v16m8-8H4" />
					</svg>
					<span>Thêm khoản chi ngày này</span>
				</button>

				<button
					type="button"
					onclick={() => (showDayDetailModal = false)}
					class="px-4 py-2 rounded-xl text-xs font-medium text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800"
				>
					Đóng
				</button>
			</div>
		</div>
	</div>
{/if}

<!-- MODAL: DELETE TRANSACTION CONFIRM -->
{#if showDeleteConfirm && txToDelete}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-in fade-in duration-200">
		<div class="w-full max-w-sm bg-zinc-900 border border-zinc-800 rounded-2xl shadow-2xl p-6 space-y-4">
			<div class="flex items-center gap-3 text-rose-400">
				<div class="w-10 h-10 rounded-xl bg-rose-500/10 border border-rose-500/20 flex items-center justify-center">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-5 h-5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 7l-.867 12.142A2 2 0 0116.138 21H7.862a2 2 0 01-1.995-1.858L5 7m5 4v6m4-6v6m1-10V4a1 1 0 00-1-1h-4a1 1 0 00-1 1v3M4 7h16" />
					</svg>
				</div>
				<h3 class="text-base font-bold text-zinc-100">Xóa Giao Dịch</h3>
			</div>

			<p class="text-xs text-zinc-400">
				Bạn có chắc chắn muốn xóa giao dịch "<strong class="text-zinc-200">{txToDelete.description}</strong>" ({formatVND(txToDelete.amount)})?
			</p>

			<div class="flex items-center justify-end gap-2 pt-3 border-t border-zinc-800 text-xs">
				<button
					type="button"
					onclick={() => {
						showDeleteConfirm = false;
						txToDelete = null;
					}}
					class="px-4 py-2 rounded-xl font-medium text-zinc-400 hover:text-zinc-200 hover:bg-zinc-800"
				>
					Hủy
				</button>
				<button
					type="button"
					onclick={deleteTransaction}
					class="px-4 py-2 rounded-xl font-semibold bg-rose-600 hover:bg-rose-500 text-white shadow-lg shadow-rose-950/40"
				>
					Xác nhận xóa
				</button>
			</div>
		</div>
	</div>
{/if}
