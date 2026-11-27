-- V5: Admin-controllable social media channels (Instagram, Facebook, LinkedIn)
-- and Founder / Owner Profile (photo, name, title, description) for storefront footer & About page.
-- Compatible with PostgreSQL 16 and H2 PostgreSQL test mode.

ALTER TABLE store_settings ADD COLUMN IF NOT EXISTS instagram_url VARCHAR(500);
ALTER TABLE store_settings ADD COLUMN IF NOT EXISTS facebook_url VARCHAR(500);
ALTER TABLE store_settings ADD COLUMN IF NOT EXISTS linkedin_url VARCHAR(500);
ALTER TABLE store_settings ADD COLUMN IF NOT EXISTS owner_name VARCHAR(120);
ALTER TABLE store_settings ADD COLUMN IF NOT EXISTS owner_title VARCHAR(160);
ALTER TABLE store_settings ADD COLUMN IF NOT EXISTS owner_description TEXT;
ALTER TABLE store_settings ADD COLUMN IF NOT EXISTS owner_photo_url VARCHAR(500);

UPDATE store_settings
SET
    instagram_url = COALESCE(NULLIF(instagram_url, ''), 'https://www.instagram.com/lucabrasiinternational/'),
    facebook_url = COALESCE(NULLIF(facebook_url, ''), 'https://www.facebook.com/lucabrasiinternational/'),
    linkedin_url = COALESCE(NULLIF(linkedin_url, ''), 'https://www.linkedin.com/company/luca-brasi-international/'),
    owner_name = COALESCE(NULLIF(owner_name, ''), 'Tarun'),
    owner_title = COALESCE(NULLIF(owner_title, ''), 'Founder & Managing Director, Luca Brasi International'),
    owner_description = COALESCE(
        NULLIF(owner_description, ''),
        'Driven by a passion for timeless menswear and authentic full-grain leather craftsmanship, Tarun founded Luca Brasi International in Yamuna Nagar, Haryana with a clear vision: bring international-standard formal footwear, tailored shirts, blazers, and modern essentials across India through honest materials, trusted showroom partners, and personal accountability on every order.'
    ),
    owner_photo_url = COALESCE(owner_photo_url, '')
WHERE id = 1;
