-- Oracle. Product questions become a two-way Q&A: shoppers ask on a product's page, the shop answers.
--   product_id / user_id : the product asked about and who asked (NULL for questions made before this version)
--   answer ...           : the shop's reply, shown on the product page to every shopper
--   user_age             : NULL when the asker's birthday is unknown
ALTER TABLE product_questions ADD (
    product_id  NUMBER(19),
    user_id     NUMBER(19),
    answer      NVARCHAR2(2000),
    answered_by NUMBER(19),
    answered_at TIMESTAMP
);
ALTER TABLE product_questions MODIFY (user_age NULL);
CREATE INDEX ix_questions_product ON product_questions (product_id, asked_at);
CREATE INDEX ix_questions_user ON product_questions (user_id, asked_at);
