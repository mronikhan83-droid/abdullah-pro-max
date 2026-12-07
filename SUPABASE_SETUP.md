# Supabase setup (v1.5.0)

1. Supabase dashboard -> Authentication -> Users -> Add user (email + password, Auto Confirm ON).
2. Tell Claude your user id (or run in SQL editor):
   `insert into public.shop_owners(user_id) select id from auth.users where email = 'YOUR_EMAIL';`
3. App -> Settings -> SUPABASE: enter Project URL, Publishable key, email, password -> "সাইন ইন ও সিঙ্ক".

Tables: shop_products, shop_info, shop_training, shop_orders, shop_history (RLS: owner only).
